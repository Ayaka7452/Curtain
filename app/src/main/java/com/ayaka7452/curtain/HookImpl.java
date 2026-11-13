package com.ayaka7452.curtain;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** system_server 内的电源键 hook：把瞬间硬切改成带渐变的假熄屏。 */
public final class HookImpl {

    private static boolean sInstalled;
    private static boolean sScreenOff;
    private static boolean sAnimating;

    private static Handler sHandler;
    private static FadeOverlay sOverlay;

    private HookImpl() {
    }

    public static synchronized void install(final ClassLoader classLoader, Context context) {
        if (sInstalled) {
            return;
        }
        sHandler = new Handler(Looper.getMainLooper());
        sOverlay = new FadeOverlay(context, sHandler);

        try {
            Class<?> phoneWindowManager = XposedHelpers.findClass(
                    "com.android.server.policy.PhoneWindowManager", classLoader);
            XposedBridge.hookAllMethods(phoneWindowManager, "powerPress", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    // 主开关关闭：完全不干预，系统按原生逻辑正常熄屏 / 休眠
                    if (!XPrefs.getBoolean(Prefs.KEY_ENABLED, false)) {
                        return;
                    }
                    param.setResult(null);
                    sHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            toggle(classLoader);
                        }
                    });
                }
            });
            sInstalled = true;
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static void toggle(final ClassLoader classLoader) {
        if (sAnimating) {
            return; // 动画进行中，忽略连按
        }
        sAnimating = true;

        int fadeMs = XPrefs.getInt(Prefs.KEY_FADE_MS, Prefs.DEFAULT_FADE_MS);
        int duration = Math.max(Prefs.MIN_FADE_MS, Math.min(Prefs.MAX_FADE_MS, fadeMs));

        if (!sScreenOff) {
            // 息屏：先渐变到全黑，最后才关显示电源
            sOverlay.fadeTo(1f, duration, new Runnable() {
                @Override
                public void run() {
                    DisplayPower.setMode(classLoader, DisplayPower.MODE_OFF);
                    sOverlay.remove();
                    sScreenOff = true;
                    sAnimating = false;
                }
            });
        } else {
            // 开屏：先铺满黑，点亮显示，再淡出，避免亮一下再变黑
            sOverlay.setFull();
            DisplayPower.setMode(classLoader, DisplayPower.MODE_ON);
            sOverlay.fadeTo(0f, duration, new Runnable() {
                @Override
                public void run() {
                    sOverlay.remove();
                    sScreenOff = false;
                    sAnimating = false;
                }
            });
        }
    }
}
