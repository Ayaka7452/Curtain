package com.ayaka7452.curtain;

import android.content.Context;

import java.lang.reflect.Field;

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
        // 1. ActivityManagerService.systemReady：拿到系统 Context 后安装电源键 hook
        try {
            Class<?> ams = XposedHelpers.findClass(
                    "com.android.server.am.ActivityManagerService", lpparam.classLoader);
            XposedBridge.hookAllMethods(ams, "systemReady", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Context context = findContext(param.thisObject);
                        XPrefs.attach(context);
                        HookImpl.install(lpparam.classLoader, context);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        // 2. 永不睡眠：必须与 Curtain 主开关联动。
        //    主开关关掉时这里不再强制返回 true，屏幕正常熄灭、系统正常休眠，避免烧屏。
        try {
            Class<?> pms = XposedHelpers.findClass(
                    "com.android.server.power.PowerManagerService", lpparam.classLoader);
            XposedBridge.hookAllMethods(pms, "isBeingKeptAwakeLocked", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (XPrefs.getBoolean(Prefs.KEY_ENABLED, false)
                            && XPrefs.getBoolean(Prefs.KEY_KEEP_AWAKE, false)) {
                        param.setResult(true);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    /** 从 AMS 实例（或其父类）里找系统 Context 字段。 */
    private static Context findContext(Object obj) throws Exception {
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
}
