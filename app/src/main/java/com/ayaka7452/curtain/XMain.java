package com.ayaka7452.curtain;

import android.content.Context;

import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** LSPosed 入口，见 assets/xposed_init。 */
public class XMain implements IXposedHookLoadPackage {

    private static final String LOG = "Curtain: ";

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if ("android".equals(lpparam.packageName)) {
            log("system_server loaded, process=" + lpparam.processName);
            hookSystemServer(lpparam);
        } else if (BuildConfig.APPLICATION_ID.equals(lpparam.packageName)) {
            hookSelf(lpparam);
        }
    }

    /** 自激活检测：只代表模块被注入了自身进程，不代表系统框架 hook 已生效。 */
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
            log("self hook installed (module process only)");
        } catch (Throwable t) {
            log("self hook failed -> " + t);
        }
    }

    private void hookSystemServer(final XC_LoadPackage.LoadPackageParam lpparam) {
        XPrefs.init();
        log("prefs init: " + XPrefs.describe());

        // 尽早拿 system_server Context，写「系统框架已注入」标记
        Context early = tryEarlyContext(lpparam.classLoader);
        if (early != null) {
            HookImpl.attachContext(early);
            FrameworkState.mark(early);
            log("early system context OK, framework state marked");
        } else {
            log("early system context unavailable, retry in systemReady");
        }

        XC_MethodHook onReady = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    Context context = HookImpl.findContext(param.thisObject);
                    HookImpl.attachContext(context);
                    FrameworkState.mark(context);
                    HookImpl.install(lpparam.classLoader, context);
                    log("ready via " + param.method.getName() + ", context=" + (context != null));
                } catch (Throwable t) {
                    log("ready hook failed -> " + t);
                    HookImpl.install(lpparam.classLoader, null);
                }
            }
        };

        hookAll("com.android.server.policy.PhoneWindowManager", lpparam.classLoader, "systemReady", onReady);
        hookAll("com.android.server.policy.PhoneWindowManager", lpparam.classLoader, "init", onReady);
        hookAll("com.android.server.am.ActivityManagerService", lpparam.classLoader, "systemReady", onReady);

        // 立即安装电源键 hook，不依赖任何 systemReady 回调命中
        HookImpl.install(lpparam.classLoader, early);

        // 永不睡眠：主开关 + 保持唤醒同时开启才拦截；主开关一关立刻交还系统
        try {
            Class<?> pms = XposedHelpers.findClass(
                    "com.android.server.power.PowerManagerService", lpparam.classLoader);
            Set<XC_MethodHook.Unhook> hooked = XposedBridge.hookAllMethods(
                    pms, "isBeingKeptAwakeLocked", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            boolean enabled = XPrefs.getBoolean(Prefs.KEY_ENABLED, false);
                            HookImpl.onEnabledState(enabled);
                            if (enabled && XPrefs.getBoolean(Prefs.KEY_KEEP_AWAKE,
                                    Prefs.DEFAULT_KEEP_AWAKE)) {
                                param.setResult(true);
                            }
                        }
                    });
            log("isBeingKeptAwakeLocked hooked=" + hooked.size());
            if (hooked.isEmpty()) {
                log("WARNING: isBeingKeptAwakeLocked not found, keep-awake inactive");
            }
        } catch (Throwable t) {
            log("PowerManagerService hook failed -> " + t);
        }
    }

    private static void hookAll(String className, ClassLoader cl, String method, XC_MethodHook cb) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            Set<XC_MethodHook.Unhook> hooked = XposedBridge.hookAllMethods(c, method, cb);
            log(className + "." + method + " hooked=" + hooked.size());
        } catch (Throwable t) {
            log(className + "." + method + " unavailable -> " + t);
        }
    }

    private static Context tryEarlyContext(ClassLoader cl) {
        try {
            Class<?> at = XposedHelpers.findClass("android.app.ActivityThread", cl);
            Object app = XposedHelpers.callStaticMethod(at, "currentApplication");
            return app instanceof Context ? (Context) app : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
