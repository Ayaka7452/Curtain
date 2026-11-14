package com.ayaka7452.curtain;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * system_server 内的 hook。
 *
 * 装载方式对齐原版 {@code HookImpl.main(ClassLoader)}：classLoader 允许为 null
 * （zygote 路径），XposedHelpers 会回落到 boot classloader 去找系统服务类。
 * 原版只 hook PhoneWindowManager.powerPress，这里保持同一条路径，
 * 仅把「瞬间硬切显示电源」换成渐变，并把「永不睡眠」与主开关联动。
 *
 * 注意：initZygote 阶段 zygote 还没有 main Looper，因此这里绝不能提前创建
 * Handler / 遮罩，一律延迟到首次电源键或拿到系统 Context 时再初始化。
 */
public final class HookImpl {

    private static final String LOG = "Curtain: ";
    /** 连按 / 多重载重复触发的去抖窗口 */
    private static final long DEBOUNCE_MS = 350;

    /**
     * 电源键入口。原版只挂 {@code PhoneWindowManager.powerPress}；
     * Android 12+ 短按先到 PowerKeyRule.onPress 再到 powerPress，部分厂商 ROM
     * 会在 onPress 里直接熄屏而不经过 powerPress，因此补一条兜底入口。
     * 主路径仍是原版的 powerPress。
     */
    private static final String[][] POWER_TARGETS = {
            {"com.android.server.policy.PhoneWindowManager", "powerPress"},
            {"com.android.server.policy.PhoneWindowManager$PowerKeyRule", "onPress"},
            {"com.android.server.policy.SingleKeyGestureDetector$PowerKeyRule", "onPress"},
    };

    private static boolean sPowerInstalled;
    private static int sPowerHookCount;
    /** 以「Class 身份 + 方法名」去重，允许不同 classLoader 各自重试安装。 */
    private static final Set<String> sHookedTargets = new HashSet<>();
    private static final Set<String> sMissingTargets = new HashSet<>();
    private static boolean sKeepAwakeInstalled;
    private static boolean sScreenOff;
    private static boolean sAnimating;
    private static boolean sLastEnabled;
    private static boolean sEnabledKnown;
    private static long sLastToggleAt;

    private static Handler sHandler;
    private static FadeOverlay sOverlay;
    /** null 表示使用 boot classloader（原版 zygote 路径） */
    private static ClassLoader sClassLoader;

    private HookImpl() {
    }

    /** 对齐原版 main(ClassLoader)，可由 initZygote / handleLoadPackage / systemReady 重复调用，内部幂等。 */
    public static synchronized void main(ClassLoader classLoader) {
        installPowerHook(classLoader);
        installKeepAwakeHook(classLoader);
    }

    public static synchronized String status() {
        return "powerHooks=" + sPowerHookCount
                + ", keepAwakeHook=" + sKeepAwakeInstalled
                + ", classLoader=" + (sClassLoader == null ? "boot" : "system_server")
                + ", overlay=" + (sOverlay != null && sOverlay.hasContext())
                + ", " + (sClassLoader == null ? "prefs=deferred" : XPrefs.describe());
    }

    /**
     * 原版主路径：findClass(PhoneWindowManager) + hookAllMethods("powerPress")。
     *
     * 与上一版的两点差别（都是为了修「按电源键完全没反应」）：
     *  1) 不再用全局 sPowerInstalled 一次性短路。旧写法若 initZygote(null) 阶段
     *     命中了一个 boot classloader 里的同名类，handleLoadPackage(android) 拿到
     *     真正的 system_server classLoader 时就直接 return，hook 永远装在错的类上。
     *     现在按「Class 身份 + 方法名」去重，每个 classLoader 都能重试。
     *  2) 多挂一个 Android 12+ / 厂商 ROM 的 onPress 兜底入口。
     */
    private static void installPowerHook(final ClassLoader classLoader) {
        if (classLoader != null) {
            sClassLoader = classLoader;
        }
        final String loaderTag = classLoader == null ? "boot" : "system_server";
        for (String[] target : POWER_TARGETS) {
            final String className = target[0];
            final String method = target[1];
            Class<?> clazz;
            try {
                clazz = XposedHelpers.findClass(className, classLoader);
            } catch (Throwable t) {
                if (sMissingTargets.add(loaderTag + ":" + className)) {
                    log("power target missing: " + className
                            + " [" + loaderTag + "] -> " + t);
                }
                continue;
            }
            String key = System.identityHashCode(clazz) + ":" + method;
            if (!sHookedTargets.add(key)) {
                continue;
            }
            try {
                Set<XC_MethodHook.Unhook> hooked = XposedBridge.hookAllMethods(
                        clazz, method, powerHook(className + "." + method));
                log("hook " + className + "." + method + " -> " + hooked.size()
                        + " [" + loaderTag + "]");
                sPowerHookCount += hooked.size();
            } catch (Throwable t) {
                // 安装失败时放开去重键，让后续拿到真实 classLoader 时能再试一次
                sHookedTargets.remove(key);
                log("hook " + className + "." + method + " failed -> " + t);
            }
        }
        sPowerInstalled = sPowerHookCount > 0;
        if (!sPowerInstalled) {
            log("WARNING: no power key hook installed [" + loaderTag + "]");
        }
    }

    /** 原版：hookAllMethods(PowerManagerService, "isBeingKeptAwakeLocked")。 */
    private static void installKeepAwakeHook(ClassLoader classLoader) {
        try {
            Class<?> pms = XposedHelpers.findClass(
                    "com.android.server.power.PowerManagerService", classLoader);
            String key = System.identityHashCode(pms) + ":isBeingKeptAwakeLocked";
            if (!sHookedTargets.add(key)) {
                return;
            }
            Set<XC_MethodHook.Unhook> hooked = XposedBridge.hookAllMethods(
                    pms, "isBeingKeptAwakeLocked", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            // 与原版的区别：必须主开关开启才拦截，避免「没开假熄屏也一直亮屏」
                            boolean enabled = XPrefs.getBoolean(Prefs.KEY_ENABLED, false);
                            if (enabled && XPrefs.getBoolean(Prefs.KEY_KEEP_AWAKE,
                                    Prefs.DEFAULT_KEEP_AWAKE)) {
                                param.setResult(true);
                            }
                        }
                    });
            log("isBeingKeptAwakeLocked hooked=" + hooked.size());
            if (!hooked.isEmpty()) {
                sKeepAwakeInstalled = true;
            }
        } catch (Throwable t) {
            log("keep-awake hook failed -> " + t);
        }
    }

    private static XC_MethodHook powerHook(final String source) {
        return new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                boolean enabled;
                try {
                    // 原版：每次按键都 reload 配置，power 为 false 就完全不干预。
                    // 这里额外把配置文件的可读状态打进日志，方便判断「没反应」
                    // 到底是 hook 没命中，还是开关根本没被读到。
                    enabled = XPrefs.getBoolean(Prefs.KEY_ENABLED, false);
                    log("power key <- " + source + ", enabled=" + enabled
                            + ", screenOff=" + sScreenOff + ", " + XPrefs.describe());
                } catch (Throwable t) {
                    log("power key pre-check failed (" + source + ") -> " + t);
                    return;
                }
                if (!enabled) {
                    return;
                }
                // 同步吞掉原生电源键逻辑。必须尽早 setResult：XposedBridge 在
                // before hook 抛异常时会继续执行原方法，那正是「普通锁屏」的表现。
                param.setResult(null);
                try {
                    onEnabledState(enabled);
                    ensureRuntime(param.thisObject);

                    long now = SystemClock.uptimeMillis();
                    if (sAnimating || now - sLastToggleAt < DEBOUNCE_MS) {
                        log("power key ignored (debounce / animating)");
                        return;
                    }
                    sLastToggleAt = now;
                    if (sHandler != null) {
                        sHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                toggle();
                            }
                        });
                    } else {
                        toggle();
                    }
                } catch (Throwable t) {
                    log("power hook body failed -> " + t);
                }
            }
        };
    }

    /** zygote 阶段没有 Looper / Context，首次按键（已在 system_server 主线程）时才初始化。 */
    private static synchronized void ensureRuntime(Object owner) {
        ensureHandler();
        if ((sOverlay == null || !sOverlay.hasContext()) && owner != null) {
            try {
                attachContext(findContext(owner));
            } catch (Throwable t) {
                log("system context unavailable, instant switch -> " + t);
            }
        }
    }

    private static void ensureHandler() {
        if (sHandler != null) {
            return;
        }
        try {
            Looper looper = Looper.getMainLooper();
            if (looper != null) {
                sHandler = new Handler(looper);
            }
        } catch (Throwable t) {
            log("main looper unavailable -> " + t);
        }
    }

    /** 系统 Context 到位后，把遮罩、配置兜底通道与自检标记升级到可用状态。 */
    public static synchronized void attachContext(Context context) {
        if (context == null) {
            return;
        }
        ensureHandler();
        if (sHandler != null && (sOverlay == null || !sOverlay.hasContext())) {
            sOverlay = new FadeOverlay(context, sHandler);
        }
        XPrefs.attach(context);
        // 把 system_server 内部状态（hook 数量、配置可读性、ROM 版本）带回给 App，
        // 真机出问题时长按主界面状态行即可看到，不用再去抓框架日志。
        FrameworkState.mark(context,
                "Android " + android.os.Build.VERSION.SDK_INT + ", " + status());
    }

    /** 从系统服务实例（或其父类）里找 Context 字段，对齐原版 getContext()。 */
    public static Context findContext(Object obj) throws Exception {
        if (obj == null) {
            throw new IllegalArgumentException("Curtain: null service instance");
        }
        for (Class<?> type = obj.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Context.class.equals(field.getType())) {
                    field.setAccessible(true);
                    Object value = field.get(obj);
                    if (value instanceof Context) {
                        return (Context) value;
                    }
                }
            }
        }
        throw new IllegalStateException("Curtain: system Context not found");
    }

    /** 尽早拿 system_server Context 做自检标记，拿不到不影响功能。 */
    public static Context tryEarlyContext(ClassLoader cl) {
        try {
            Class<?> at = XposedHelpers.findClass("android.app.ActivityThread", cl);
            Object app = XposedHelpers.callStaticMethod(at, "currentApplication");
            return app instanceof Context ? (Context) app : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 主开关变化时复位显示状态。
     * 关掉开关时若正处于假熄屏（显示电源被我们关掉），必须把显示电源还回去，
     * 否则系统以为屏幕还亮着，屏幕会一直黑着甚至有烧屏风险。
     */
    public static synchronized void onEnabledState(final boolean enabled) {
        if (sEnabledKnown && enabled == sLastEnabled) {
            return;
        }
        sEnabledKnown = true;
        sLastEnabled = enabled;
        log("enabled state -> " + enabled);
        Runnable reset = new Runnable() {
            @Override
            public void run() {
                if (sOverlay != null) {
                    sOverlay.cancel();
                }
                sAnimating = false;
                if (!enabled && sScreenOff) {
                    DisplayPower.setMode(sClassLoader, DisplayPower.MODE_ON);
                }
                sScreenOff = false;
            }
        };
        if (sHandler != null) {
            sHandler.post(reset);
        } else {
            reset.run();
        }
    }

    private static void toggle() {
        if (sAnimating) {
            return;
        }

        // 拿不到 Context / Handler 时降级为原版的瞬间切换，功能不丢
        if (sHandler == null || sOverlay == null || !sOverlay.hasContext()) {
            log("toggle (instant fallback), screenOff=" + sScreenOff);
            DisplayPower.setMode(sClassLoader,
                    sScreenOff ? DisplayPower.MODE_ON : DisplayPower.MODE_OFF);
            sScreenOff = !sScreenOff;
            return;
        }

        sAnimating = true;
        int fadeMs = XPrefs.getInt(Prefs.KEY_FADE_MS, Prefs.DEFAULT_FADE_MS);
        int duration = Math.max(Prefs.MIN_FADE_MS, Math.min(Prefs.MAX_FADE_MS, fadeMs));
        log("toggle -> " + (sScreenOff ? "wake" : "fake-sleep") + ", fade=" + duration + "ms");

        try {
            if (!sScreenOff) {
                // 息屏：先渐变到全黑，最后才关显示电源
                sOverlay.fadeTo(1f, duration, new Runnable() {
                    @Override
                    public void run() {
                        try {
                            DisplayPower.setMode(sClassLoader, DisplayPower.MODE_OFF);
                            sOverlay.remove();
                            sScreenOff = true;
                        } finally {
                            sAnimating = false;
                        }
                    }
                });
            } else {
                // 开屏：先铺满黑，点亮显示，再淡出，避免亮一下再变黑
                sOverlay.setFull();
                DisplayPower.setMode(sClassLoader, DisplayPower.MODE_ON);
                sOverlay.fadeTo(0f, duration, new Runnable() {
                    @Override
                    public void run() {
                        try {
                            sOverlay.remove();
                            sScreenOff = false;
                        } finally {
                            sAnimating = false;
                        }
                    }
                });
            }
        } catch (Throwable t) {
            log("toggle failed -> " + t);
            sAnimating = false;
        }
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
