package com.ayaka7452.curtain;

import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** LSPosed 入口，见 assets/xposed_init。 */
public class XMain implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if ("android".equals(lpparam.packageName)) {
            hookSystemServer(lpparam);
        } else if (BuildConfig.APPLICATION_ID.equals(lpparam.packageName)) {
            hookSelf(lpparam);
        }
    }

    /** 自激活检测：模块生效时 getActiveVersion() 会返回当前版本号。 */
    private void hookSelf(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.ayaka7452.curtain.MainActivity",
                    lpparam.classLoader,
                    "getActiveVersion",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            param.setResult(BuildConfig.VERSION_CODE);
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private void hookSystemServer(final XC_LoadPackage.LoadPackageParam lpparam) {
        // 配置读取尽早初始化，不依赖任何系统就绪回调
        XPrefs.init();

        // 1. 系统就绪时补上系统 Context（用于挂渐变遮罩）与兜底配置通道
        XC_MethodHook onReady = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    Context context = HookImpl.findContext(param.thisObject);
                    HookImpl.attachContext(context);
                    HookImpl.install(lpparam.classLoader, context);
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        };

        try {
            Class<?> pwm = XposedHelpers.findClass(
                    "com.android.server.policy.PhoneWindowManager", lpparam.classLoader);
            XposedBridge.hookAllMethods(pwm, "systemReady", onReady);
            XposedBridge.hookAllMethods(pwm, "init", onReady);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        try {
            Class<?> ams = XposedHelpers.findClass(
                    "com.android.server.am.ActivityManagerService", lpparam.classLoader);
            XposedBridge.hookAllMethods(ams, "systemReady", onReady);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        // 2. 立即安装电源键 hook：不依赖任何 systemReady 回调是否命中。
        //    此时没有 Context，遮罩先降级；首次按电源键时从 PhoneWindowManager 实例取到 Context 再升级。
        HookImpl.install(lpparam.classLoader, null);

        // 3. 永不睡眠：只有主开关和「保持唤醒」同时开启才拦截，避免烧屏。
        try {
            Class<?> pms = XposedHelpers.findClass(
                    "com.android.server.power.PowerManagerService", lpparam.classLoader);
            XposedBridge.hookAllMethods(pms, "isBeingKeptAwakeLocked", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    boolean enabled = XPrefs.getBoolean(Prefs.KEY_ENABLED, false);
                    HookImpl.onEnabledState(enabled);
                    if (enabled && XPrefs.getBoolean(Prefs.KEY_KEEP_AWAKE, false)) {
                        param.setResult(true);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }
}
