package com.ayaka7452.curtain;

import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * system_server 内的电源键 hook。
 *
 * 主流程完全对齐旧模块（me.neversleep.plusplus / HookImpl.main）：
 *  XSharedPreferences("x_conf") -> makeWorldReadable -> reload ->
 *  hookAllMethods(PhoneWindowManager, "powerPress")，beforeHookedMethod 里
 *  reload -> power 为 false 直接放行 -> setDisplayPowerMode(token, mode) 0&lt;-&gt;2 ->
 *  setResult(null) 吞掉原生电源键逻辑（同步执行）。
 *
 * 与旧模块仅有的行为差别（已拍板保留）：切换前加渐变遮罩（fade_ms），
 * 拿不到系统 Context / 遮罩时降级为旧模块的瞬间切换，功能不丢。
 */
public final class HookImpl {

    public static final String TAG = "curtain";

    /** SurfaceControl.POWER_MODE_OFF / POWER_MODE_NORMAL，与旧模块一致 */
    static final int MODE_OFF = 0;
    static final int MODE_ON = 2;

    private static Handler sHandler;
    private static FadeOverlay sOverlay;
    private static boolean sAnimating;

    private HookImpl() {
    }

    /** 对齐旧模块 main(ClassLoader)：可被 initZygote / systemReady 重复调用。 */
    public static void main(final ClassLoader classLoader) {
        try {
            final XSharedPreferences prefs =
                    new XSharedPreferences(BuildConfig.APPLICATION_ID, Prefs.FILE);
            try {
                prefs.makeWorldReadable();
            } catch (Throwable ignored) {
            }
            prefs.reload();
            XposedBridge.hookAllMethods(
                    XposedHelpers.findClass(
                            "com.android.server.policy.PhoneWindowManager", classLoader),
                    "powerPress",
                    new XC_MethodHook() {
                        int mode = 0;
                        boolean enabledKnown;
                        boolean lastEnabled;

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                XUtils.xLog(TAG, "beforeHookedMethod: start");
                                prefs.reload();
                                boolean enabled = prefs.getBoolean(Prefs.KEY_ENABLED, false);
                                if (!enabled) {
                                    XUtils.xLog(TAG, "beforeHookedMethod: power is false");
                                    return;
                                }
                                // 主开关从关到开：若上次假熄屏残留（黑屏），先复位。
                                // 主开关从开到关不会走到这里（上面已放行），
                                // isBeingKeptAwakeLocked 侧的交还由系统自行恢复。
                                if (enabledKnown && enabled != lastEnabled && mode != 0) {
                                    restoreDisplay(classLoader);
                                    mode = 0;
                                }
                                enabledKnown = true;
                                lastEnabled = enabled;

                                // 系统本就息屏（正常锁屏 / 超时灭屏 / AOD，wakefulness
                                // 非 AWAKE）：不再叠加遮罩，复位假状态并放行原生电源键
                                // （正常唤醒）。假息屏只关 display power mode、不动
                                // wakefulness，isInteractive 仍为 true，不受影响。
                                if (!isInteractive()) {
                                    XUtils.xLog(TAG,
                                            "beforeHookedMethod: system asleep, pass through");
                                    if (sOverlay != null && sHandler != null) {
                                        sHandler.post(new Runnable() {
                                            @Override
                                            public void run() {
                                                sOverlay.cancel();
                                            }
                                        });
                                    }
                                    sAnimating = false;
                                    mode = 0;
                                    return;
                                }

                                XUtils.xLog(TAG, "beforeHookedMethod: power is true");
                                // 渐变必须先拦下原生锁屏，再异步做动画，所以
                                // setResult 提前到切换之前；旧模块是切换后设置，
                                // 二者对外表现一致（原生熄屏逻辑被吞掉）。
                                param.setResult(null);
                                if (sAnimating) {
                                    XUtils.xLog(TAG, "beforeHookedMethod: animating, skip");
                                    return;
                                }
                                IBinder displayBinder = HookImpl.getDisplayBinder(classLoader);
                                if (displayBinder == null) {
                                    XUtils.xLog(TAG, "display token unavailable");
                                    return;
                                }
                                final int target = (mode == 0) ? MODE_OFF : MODE_ON;
                                final boolean toOff = (mode == 0);
                                switchDisplay(classLoader, displayBinder, target, toOff);
                                mode = (mode == 0) ? 2 : 0;
                                XUtils.xLog(TAG, "replace success, target=" + target);
                            } catch (Throwable th) {
                                XUtils.xLog(TAG, "beforeHookedMethod: error:", th);
                            }
                        }
                    });
            XUtils.xLog(TAG, "main: Hook success");
        } catch (Throwable th) {
            XUtils.xLog(TAG, "main: error:" + th.getMessage(), th);
        }
    }

    /**
     * 与旧模块 getDisplayBinder 同款：按 SDK 分级拿内置屏 token。
     * &lt;29 getBuiltInDisplay(0) / &lt;34 getInternalDisplayToken / ≥34 DisplayControl。
     */
    static IBinder getDisplayBinder(ClassLoader classLoader) {
        try {
            Class<?> sc = XposedHelpers.findClass("android.view.SurfaceControl", classLoader);
            if (android.os.Build.VERSION.SDK_INT < 34) {
                if (android.os.Build.VERSION.SDK_INT < 29) {
                    return (IBinder) XposedHelpers.callStaticMethod(
                            sc, "getBuiltInDisplay", Integer.valueOf(0));
                }
                return (IBinder) XposedHelpers.callStaticMethod(sc, "getInternalDisplayToken");
            }
            Class<?> dc = XposedHelpers.findClass(
                    "com.android.server.display.DisplayControl", classLoader);
            long[] ids = (long[]) XposedHelpers.callStaticMethod(dc, "getPhysicalDisplayIds");
            if (ids != null && ids.length != 0) {
                return (IBinder) XposedHelpers.callStaticMethod(
                        dc, "getPhysicalDisplayToken", Long.valueOf(ids[0]));
            }
            return null;
        } catch (Throwable th) {
            XUtils.xLog(TAG, "getDisplayBinder", th);
            return null;
        }
    }

    /**
     * 拿到系统 Context 后创建渐变遮罩（AMS.systemReady 之后调用）。
     * 拿不到时功能照常，只是退化为瞬间切换。
     */
    public static synchronized void attachContext(Context context) {
        if (context == null) {
            return;
        }
        ensureHandler();
        if (sHandler != null && sOverlay == null) {
            sOverlay = new FadeOverlay(context, sHandler);
        }
    }

    private static synchronized void ensureHandler() {
        if (sHandler != null) {
            return;
        }
        try {
            Looper looper = Looper.getMainLooper();
            if (looper != null) {
                sHandler = new Handler(looper);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 关主开关复位：取消进行中的渐变，把显示电源还给系统。 */
    static synchronized void restoreDisplay(final ClassLoader classLoader) {
        Runnable reset = new Runnable() {
            @Override
            public void run() {
                try {
                    if (sOverlay != null) {
                        sOverlay.cancel();
                    }
                    sAnimating = false;
                    IBinder token = getDisplayBinder(classLoader);
                    if (token != null) {
                        Class<?> sc = XposedHelpers.findClass(
                                "android.view.SurfaceControl", classLoader);
                        XposedHelpers.callStaticMethod(
                                sc, "setDisplayPowerMode", token, Integer.valueOf(MODE_ON));
                    }
                } catch (Throwable th) {
                    XUtils.xLog(TAG, "restoreDisplay: error:", th);
                }
            }
        };
        if (sHandler != null) {
            sHandler.post(reset);
        } else {
            reset.run();
        }
    }

    /**
     * 执行一次显示切换：有遮罩时带渐变（拍板保留），否则旧模块式瞬间切换。
     * mode 0&lt;-&gt;2 的翻转由调用方（powerPress hook 内的 mode 字段）负责。
     * 息屏后遮罩保留全黑（不移除），开屏时直接在已有遮罩上淡出——这是
     * 「开屏闪一下」的修复：新窗口从 addView 到真正上屏有合成延迟，
     * 点亮显示不能等它，但已有窗口没有这个延迟。
     */
    private static void switchDisplay(final ClassLoader classLoader,
                                      final IBinder token, final int target, boolean toOff) {
        int fadeMs = readFadeMs();
        boolean canFade = sHandler != null && sOverlay != null && sOverlay.hasContext()
                && fadeMs > 0 && token != null;
        if (!canFade) {
            setDisplayPowerMode(classLoader, token, target);
            return;
        }
        sAnimating = true;
        if (toOff) {
            // 息屏：先渐变到全黑，最后关显示电源。遮罩保留（全黑），
            // 开屏时它已经在屏幕上，避免 addView 与点亮显示赛跑导致的闪烁。
            sOverlay.fadeTo(1f, fadeMs, new Runnable() {
                @Override
                public void run() {
                    try {
                        setDisplayPowerMode(classLoader, token, target);
                    } finally {
                        sAnimating = false;
                    }
                }
            });
        } else {
            // 开屏：遮罩已在（息屏时保留），确认全黑后点亮显示，再淡出。
            sOverlay.setFull();
            setDisplayPowerMode(classLoader, token, target);
            sOverlay.fadeTo(0f, fadeMs, new Runnable() {
                @Override
                public void run() {
                    try {
                        sOverlay.cancel();
                    } finally {
                        sAnimating = false;
                    }
                }
            });
        }
    }

    private static void setDisplayPowerMode(ClassLoader classLoader, IBinder token, int mode) {
        if (token == null) {
            return;
        }
        try {
            Class<?> sc = XposedHelpers.findClass("android.view.SurfaceControl", classLoader);
            XposedHelpers.callStaticMethod(
                    sc, "setDisplayPowerMode", token, Integer.valueOf(mode));
        } catch (Throwable th) {
            XUtils.xLog(TAG, "setDisplayPowerMode: error:", th);
        }
    }

    /**
     * 系统是否处于交互状态（wakefulness == AWAKE）。经本进程的 power 服务直查。
     * ServiceManager / IPowerManager 是 hide API，编译期不可见，走反射；
     * 读不到时按交互处理（保持旧行为，不改变开关语义）。
     */
    static boolean isInteractive() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder binder = (IBinder) XposedHelpers.callStaticMethod(
                    sm, "getService", "power");
            if (binder == null) {
                return true;
            }
            Class<?> stub = Class.forName("android.os.IPowerManager$Stub");
            Object pm = XposedHelpers.callStaticMethod(stub, "asInterface", binder);
            return (Boolean) XposedHelpers.callMethod(pm, "isInteractive");
        } catch (Throwable th) {
            XUtils.xLog(TAG, "isInteractive:", th);
            return true;
        }
    }

    private static int readFadeMs() {
        try {
            XSharedPreferences prefs =
                    new XSharedPreferences(BuildConfig.APPLICATION_ID, Prefs.FILE);
            prefs.reload();
            return Math.max(Prefs.MIN_FADE_MS,
                    Math.min(Prefs.MAX_FADE_MS,
                            prefs.getInt(Prefs.KEY_FADE_MS, Prefs.DEFAULT_FADE_MS)));
        } catch (Throwable th) {
            XUtils.xLog(TAG, "readFadeMs:", th);
            return Prefs.DEFAULT_FADE_MS;
        }
    }
}
