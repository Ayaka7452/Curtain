package com.ayaka7452.curtain;

import android.util.Log;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed 入口，见 assets/xposed_init。
 *
 * 实现完全对齐旧模块（me.neversleep.plusplus / XMain）：
 *  1) {@link #initZygote}: startsSystemServer 时调用 {@code HookImpl.main(null)}；
 *  2) {@link #handleLoadPackage}: "android"（系统框架 / system_server）时 hookAndroid，
 *     模块自身进程时 hookSelf（getActiveVersion 激活检测，与旧模块同款）；
 *  3) hookAndroid: AMS.systemReady 后用 system_server 真实 classLoader 装
 *     powerPress；并挂 PowerManagerService.isBeingKeptAwakeLocked
 *     （永不睡眠，disable_sleep）。
 *
 * 与旧模块的行为差别（均经拍板）：
 *  1) 永不睡眠为独立开关：disable_sleep 勾选即生效，不要求主开关 power 开启；
 *  2) 电源键放行状态机：系统息屏或锁屏显示中交给系统原生亮灭（见 HookImpl）；
 *  3) v1.2.7 起移除渐变遮罩，切换为旧模块同款的瞬间熄灭 / 点亮。
 */
public class XMain implements IXposedHookLoadPackage, IXposedHookZygoteInit {

    public static final String TAG = "curtain";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        XUtils.xLog(TAG, "package:" + lpparam.packageName);
        XUtils.xLog(TAG, "process:" + lpparam.processName);
        if ("android".equals(lpparam.packageName)) {
            XUtils.xLog(TAG, "start hook system_server...");
            hookAndroid(lpparam);
            XUtils.xLog(TAG, "end hook system_server...");
        }
        if (BuildConfig.APPLICATION_ID.equals(lpparam.packageName)) {
            hookSelf(lpparam);
        }
    }

    @Override
    public void initZygote(IXposedHookZygoteInit.StartupParam startupParam) throws Throwable {
        if (startupParam.startsSystemServer) {
            XUtils.xLog(TAG, "initZygote:" + startupParam.modulePath);
            XUtils.xLog(TAG, "start hook system_server...");
            HookImpl.main(null);
            XUtils.xLog(TAG, "end hook system_server...");
        }
    }

    /** 激活检测，与旧模块 hookSelf 同款：模块进程内 getActiveVersion 返回真实版本号。 */
    private void hookSelf(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        XposedHelpers.findAndHookMethod(
                BuildConfig.APPLICATION_ID + ".MainActivity",
                lpparam.classLoader,
                "getActiveVersion",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(BuildConfig.VERSION_CODE);
                    }
                });
    }

    private void hookAndroid(final XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        final XSharedPreferences prefs =
                new XSharedPreferences(BuildConfig.APPLICATION_ID, Prefs.FILE);
        try {
            prefs.makeWorldReadable();
        } catch (Throwable ignored) {
        }
        prefs.reload();

        // 与旧模块一致：systemReady 后用 system_server 真实 classLoader 装 powerPress
        XposedBridge.hookAllMethods(
                XposedHelpers.findClass(
                        "com.android.server.am.ActivityManagerService", lpparam.classLoader),
                "systemReady",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        try {
                            XUtils.xLog(TAG, "System ready");
                            HookImpl.main(param.thisObject.getClass().getClassLoader());
                        } catch (Throwable th) {
                            Log.e(TAG, Log.getStackTraceString(th));
                            XposedBridge.log(th);
                        }
                    }
                });

        // 与旧模块一致：disable_sleep 时让系统认为「有东西在保持唤醒」，永不睡眠。
        // 已拍板差别：保持唤醒为独立开关，不再要求主开关 power 开启。
        XposedBridge.hookAllMethods(
                XposedHelpers.findClass(
                        "com.android.server.power.PowerManagerService", lpparam.classLoader),
                "isBeingKeptAwakeLocked",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        prefs.reload();
                        if (prefs.getBoolean(Prefs.KEY_KEEP_AWAKE, false)) {
                            param.setResult(true);
                        }
                    }
                });
    }
}
