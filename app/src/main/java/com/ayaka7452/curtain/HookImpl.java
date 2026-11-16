package com.ayaka7452.curtain;

import android.os.IBinder;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * system_server 内的电源键 hook。
 *
 * 实现完全对齐旧模块（me.neversleep.plusplus / HookImpl.main）：
 *  XSharedPreferences("x_conf") -> makeWorldReadable -> reload ->
 *  hookAllMethods(PhoneWindowManager, "powerPress")，beforeHookedMethod 里
 *  reload -> power 为 false 直接放行 -> setDisplayPowerMode(token, mode) 0&lt;-&gt;2 ->
 *  setResult(null) 吞掉原生电源键逻辑（同步执行，瞬间熄灭 / 点亮）。
 *  v1.2.8 起电源键侧无任何附加判断（v1.2.5–v1.2.7 的锁屏 / 息屏放行
 *  状态机已按拍板移除）。
 *
 * 与旧模块仅有的行为差别（已拍板）：永不睡眠为独立开关
 * （isBeingKeptAwakeLocked 侧，见 XMain）。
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
                                IBinder displayBinder = HookImpl.getDisplayBinder(classLoader);
                                if (displayBinder == null) {
                                    XUtils.xLog(TAG, "display token unavailable");
                                    return;
                                }
                                // 与旧模块一致：同步拦截 + 同步瞬间切换，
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
}
