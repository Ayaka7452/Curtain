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
 * hook 装载路径对齐原版（该实现已在真机验证可用）：
 *  1) {@link #initZygote} 在 startsSystemServer 时调用 {@code HookImpl.main(null)}，
 *     在 zygote 阶段就把 powerPress hook 装进 system_server。这条路径不依赖
 *     LSPosed 作用域是否勾选「系统框架」，是功能能否生效的关键。
 *     null classLoader 由 XposedHelpers 回落到 boot classloader。
 *  2) {@link #handleLoadPackage} 收到 "android" 时，按原版在 AMS.systemReady 后
 *     用真实 classLoader 补装一次，同时挂 isBeingKeptAwakeLocked（永不睡眠）。
 *
 * 原版的 xposedscope 数组是空的 —— 它靠 zygote 注入而不是推荐作用域工作。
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
                FrameworkState.mark(early);
                log("early system context OK");
            }
        } catch (Throwable ignored) {
        }
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
