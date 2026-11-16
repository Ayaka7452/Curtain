package com.ayaka7452.curtain;

import android.os.IBinder;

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
 *  setResult(null) 吞掉原生电源键逻辑（同步执行，瞬间熄灭 / 点亮，无遮罩）。
 *
 * 已拍板的行为差别：
 *  1) 放行状态机：系统已息屏（wakefulness 非 AWAKE）或锁屏界面显示中
 *     （PhoneWindowManager.mKeyguardDelegate.isShowing，occluded 视为应用
 *     界面）时，电源键完全交给系统原生亮灭，不拦截、不翻转；
 *  2) 永不睡眠为独立开关（isBeingKeptAwakeLocked 侧，见 XMain）；
 *  3) v1.2.7 起移除渐变遮罩（FadeOverlay），回到旧模块的瞬间切换。
 */
public final class HookImpl {

    public static final String TAG = "curtain";

    /** SurfaceControl.POWER_MODE_OFF / POWER_MODE_NORMAL，与旧模块一致 */
    static final int MODE_OFF = 0;
    static final int MODE_ON = 2;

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
                                // 主开关从关到开：若上次假息屏残留（显示电源已关），
                                // 先把显示电源还给系统。
                                if (enabledKnown && enabled != lastEnabled && mode != 0) {
                                    restoreDisplay(classLoader);
                                    mode = 0;
                                }
                                enabledKnown = true;
                                lastEnabled = enabled;

                                // 放行规则（用户拍板的状态机）：
                                //  1) 系统息屏中（wakefulness 非 AWAKE，正常锁屏 /
                                //     超时灭屏 / AOD）：电源键交给系统点亮；
                                //  2) 锁屏界面显示中（keyguard showing）：交给系统
                                //     原生亮灭；
                                //  3) 其余（解锁状态亮屏）：瞬间熄灭 / 点亮。
                                // 假息屏只关 display power mode、不动 wakefulness，
                                // isInteractive 仍为 true 且 keyguard 不显示，不受影响。
                                boolean interactive = isInteractive();
                                boolean keyguard = isKeyguardShowing(param.thisObject);
                                if (!interactive || keyguard) {
                                    XUtils.xLog(TAG, "beforeHookedMethod: pass through ("
                                            + "interactive=" + interactive
                                            + ", keyguard=" + keyguard + ")");
                                    mode = 0;
                                    return;
                                }

                                IBinder displayBinder = HookImpl.getDisplayBinder(classLoader);
                                if (displayBinder == null) {
                                    XUtils.xLog(TAG, "display token unavailable");
                                    return;
                                }
                                // 渐变已移除：同步拦截 + 同步切换（与旧模块一致），
                                // setResult 提前到切换之前吞掉原生熄屏逻辑。
                                param.setResult(null);
                                int target = (mode == 0) ? MODE_OFF : MODE_ON;
                                setDisplayPowerMode(classLoader, displayBinder, target);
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
     * 锁屏界面是否显示中（含倒计时息屏前的亮屏锁屏）。
     *
     * 读被 hook 的 PhoneWindowManager 自己的 mKeyguardDelegate
     * （KeyguardServiceDelegate.isShowing / isOccluded）——system_server 内
     * 最权威的锁屏状态（系统自己就是用它判断的）。v1.2.5 误判根因：
     * KeyguardManager 在 system_server 里拿不到 keyguard 服务 binder
     * （该服务由 SystemUI 绑定提供，不走 ServiceManager），永远返回 false。
     *
     * occluded（相机等应用盖住锁屏）时视为非锁屏：可见的是应用界面，
     * 电源键应按用户预期熄灭 / 点亮。
     */
    static boolean isKeyguardShowing(Object phoneWindowManager) {
        if (phoneWindowManager == null) {
            return false;
        }
        try {
            Object delegate = XposedHelpers.getObjectField(
                    phoneWindowManager, "mKeyguardDelegate");
            if (delegate == null) {
                XUtils.xLog(TAG, "keyguard delegate missing");
                return false;
            }
            Boolean showing = (Boolean) XposedHelpers.callMethod(delegate, "isShowing");
            boolean showingNow = showing != null && showing;
            if (!showingNow) {
                return false;
            }
            boolean occludedNow = false;
            try {
                Boolean occluded = (Boolean) XposedHelpers.callMethod(
                        delegate, "isOccluded");
                occludedNow = occluded != null && occluded;
            } catch (Throwable ignored) {
            }
            XUtils.xLog(TAG, "keyguard showing=true, occluded=" + occludedNow);
            return !occludedNow;
        } catch (Throwable th) {
            XUtils.xLog(TAG, "isKeyguardShowing:", th);
            return false;
        }
    }

    /** 关主开关复位：把显示电源还给系统（同步执行，与旧模块同款路径）。 */
    static synchronized void restoreDisplay(final ClassLoader classLoader) {
        try {
            IBinder token = getDisplayBinder(classLoader);
            if (token != null) {
                setDisplayPowerMode(classLoader, token, MODE_ON);
            }
        } catch (Throwable th) {
            XUtils.xLog(TAG, "restoreDisplay: error:", th);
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
     * 读不到时按交互处理（保持旧模块行为，不改变开关语义）。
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
}
