package com.ayaka7452.curtain;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** system_server 内的电源键 hook：把瞬间硬切改成带渐变的假熄屏。 */
public final class HookImpl {

    private static final String LOG = "Curtain: ";
    /** 连按 / 多重载重复触发的去抖窗口 */
    private static final long DEBOUNCE_MS = 350;

    private static boolean sInstalled;
    private static boolean sScreenOff;
    private static boolean sAnimating;
    private static boolean sLastEnabled;
    private static long sLastToggleAt;

    private static Handler sHandler;
    private static FadeOverlay sOverlay;
    private static ClassLoader sClassLoader;

    private HookImpl() {
    }

    /**
     * 可由多条系统就绪路径重复调用（PhoneWindowManager / AMS），内部幂等。
     * context 为空时仍安装 hook，遮罩降级为瞬间切换，保证基本功能不丢。
     */
    public static synchronized void install(final ClassLoader classLoader, Context context) {
        if (sHandler == null) {
            sHandler = new Handler(Looper.getMainLooper());
        }
        if (sOverlay == null) {
            sOverlay = new FadeOverlay(context, sHandler);
        } else if (context != null && !sOverlay.hasContext()) {
            sOverlay = new FadeOverlay(context, sHandler);
        }
        if (classLoader != null) {
            sClassLoader = classLoader;
        }
        if (sInstalled || sClassLoader == null) {
            return;
        }

        XC_MethodHook powerHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                // 早期安装时拿不到系统 Context，这里从 PhoneWindowManager 实例补取一次
                if (sOverlay == null || !sOverlay.hasContext()) {
                    try {
                        attachContext(findContext(param.thisObject));
                    } catch (Throwable ignored) {
                    }
                }

                boolean enabled = XPrefs.getBoolean(Prefs.KEY_ENABLED, false);
                onEnabledState(enabled);
                log("power key via " + param.method.getName()
                        + ", enabled=" + enabled + ", screenOff=" + sScreenOff);

                // 主开关关闭：完全不干预，系统按原生逻辑正常熄屏 / 休眠
                if (!enabled) {
                    return;
                }
                // 开启时吞掉原生电源键逻辑，避免系统真的进入休眠
                param.setResult(null);

                long now = SystemClock.uptimeMillis();
                if (sAnimating || now - sLastToggleAt < DEBOUNCE_MS) {
                    log("power key ignored (debounce / animating)");
                    return;
                }
                sLastToggleAt = now;
                sHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        toggle();
                    }
                });
            }
        };

        int total = 0;
        try {
            Class<?> pwm = XposedHelpers.findClass(
                    "com.android.server.policy.PhoneWindowManager", sClassLoader);
            Set<XC_MethodHook.Unhook> hooked =
                    XposedBridge.hookAllMethods(pwm, "powerPress", powerHook);
            total += hooked.size();
            log("PhoneWindowManager.powerPress hooked=" + hooked.size());
            if (hooked.isEmpty()) {
                log("WARNING: powerPress not found on this ROM");
            }
        } catch (Throwable t) {
            log("powerPress hook failed -> " + t);
        }

        // Android 12+ 电源键由 SingleKeyGestureDetector 分发到 PowerKeyRule.onPress，
        // 部分 ROM 改写后不再经过 powerPress。这里用同一回调兜底，去抖保证只切换一次。
        try {
            Class<?> rule = XposedHelpers.findClass(
                    "com.android.server.policy.PhoneWindowManager$PowerKeyRule", sClassLoader);
            Set<XC_MethodHook.Unhook> hooked =
                    XposedBridge.hookAllMethods(rule, "onPress", powerHook);
            total += hooked.size();
            log("PowerKeyRule.onPress hooked=" + hooked.size());
        } catch (Throwable t) {
            log("PowerKeyRule fallback unavailable -> " + t);
        }

        if (total == 0) {
            log("ERROR: no power key hook installed, Curtain will have no effect");
            return;
        }
        sInstalled = true;
    }

    /** 系统 Context 到位后，把遮罩与配置兜底通道升级到可用状态。 */
    public static synchronized void attachContext(Context context) {
        if (context == null || sHandler == null) {
            return;
        }
        if (sOverlay == null || !sOverlay.hasContext()) {
            sOverlay = new FadeOverlay(context, sHandler);
        }
        XPrefs.attach(context);
    }

    /** 从系统服务实例（或其父类）里找 Context 字段。 */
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

    /**
     * 主开关变化时复位显示状态。
     * 关掉开关时若正处于假熄屏（显示电源被我们关掉），必须把显示电源还回去，
     * 否则系统以为屏幕还亮着，屏幕会一直黑着甚至有烧屏风险。
     */
    public static synchronized void onEnabledState(final boolean enabled) {
        if (enabled == sLastEnabled) {
            return;
        }
        sLastEnabled = enabled;
        log("enabled state -> " + enabled);
        if (sHandler == null) {
            return;
        }
        sHandler.post(new Runnable() {
            @Override
            public void run() {
                if (sOverlay != null) {
                    sOverlay.cancel();
                }
                sAnimating = false;
                if (!enabled && sScreenOff && sClassLoader != null) {
                    DisplayPower.setMode(sClassLoader, DisplayPower.MODE_ON);
                }
                sScreenOff = false;
            }
        });
    }

    private static void toggle() {
        if (sAnimating) {
            return;
        }
        sAnimating = true;

        int fadeMs = XPrefs.getInt(Prefs.KEY_FADE_MS, Prefs.DEFAULT_FADE_MS);
        int duration = Math.max(Prefs.MIN_FADE_MS, Math.min(Prefs.MAX_FADE_MS, fadeMs));
        log("toggle -> " + (sScreenOff ? "wake" : "fake-sleep")
                + ", fade=" + duration + "ms, overlay=" + (sOverlay != null && sOverlay.hasContext()));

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
            XposedBridge.log(LOG + "toggle failed -> " + t);
            sAnimating = false;
        }
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
