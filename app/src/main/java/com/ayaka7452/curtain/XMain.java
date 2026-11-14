package com.ayaka7452.curtain;

import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed 入口，见 assets/xposed_init。
 *
 * hook 装载路径：
 *  1) {@link #initZygote} 在 startsSystemServer 时调用 {@code HookImpl.main(null)}，
 *     对齐原版写法。但 Vector / LSPosed 按 scope 注入，zygote 阶段 services.jar
 *     里的 PhoneWindowManager 尚未加载，这次安装通常命中不了，仅作旧框架兼容。
 *  2) {@link #handleLoadPackage} 收到 "android" 才是主力路径：只有管理器作用域
 *     勾选了「系统框架」才会回调，用真实 classLoader 装 powerPress，
 *     并挂 isBeingKeptAwakeLocked（永不睡眠）；AMS.systemReady 后再补装一次。
 *
 * xposedscope 同时声明 system / android，保证各代框架都能命中系统框架。
 */
public class XMain implements IXposedHookLoadPackage, IXposedHookZygoteInit {

    private static final String LOG = "Curtain: ";

    @Override
    public void initZygote(final IXposedHookZygoteInit.StartupParam startupParam) throws Throwable {
        if (startupParam.startsSystemServer) {
            log("initZygote(startsSystemServer) -> install power hook in system_server early");
            HookImpl.main(null);
            log("initZygote done: " + HookImpl.status());
        }
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if ("android".equals(lpparam.packageName)) {
            log("system_server loaded, process=" + lpparam.processName);
            hookAndroid(lpparam);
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

    /** 对应原版 XMain.hookAndroid()。 */
    private void hookAndroid(final XC_LoadPackage.LoadPackageParam lpparam) {
        XPrefs.init();
        log("prefs init: " + XPrefs.describe());

        // 尽早用系统 classLoader 再装一次（zygote 那次若未命中，这里补上）
        HookImpl.main(lpparam.classLoader);
        log("after handleLoadPackage(android): " + HookImpl.status());

        // 原版路径：AMS.systemReady 后从服务实例反射拿 Context，再用该 classLoader 装 hook
        try {
            Class<?> ams = XposedHelpers.findClass(
                    "com.android.server.am.ActivityManagerService", lpparam.classLoader);
            XposedBridge.hookAllMethods(ams, "systemReady", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Context context = HookImpl.findContext(param.thisObject);
                        HookImpl.attachContext(context);
                        HookImpl.main(param.thisObject.getClass().getClassLoader());
                        log("AMS.systemReady: context OK, " + HookImpl.status());
                    } catch (Throwable t) {
                        log("AMS.systemReady hook failed -> " + t);
                        HookImpl.main(lpparam.classLoader);
                    }
                }
            });
            log("AMS.systemReady hooked");
        } catch (Throwable t) {
            log("AMS hook failed -> " + t);
        }

        // 主界面「系统框架已生效」自检标记（写不进去不影响功能）
        try {
            Context early = HookImpl.tryEarlyContext(lpparam.classLoader);
            if (early != null) {
                FrameworkState.mark(early, null);
                log("early system context OK");
            }
        } catch (Throwable ignored) {
        }
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
