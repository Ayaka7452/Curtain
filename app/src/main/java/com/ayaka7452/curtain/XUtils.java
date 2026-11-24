package com.ayaka7452.curtain;

import android.util.Log;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

/**
 * 框架内日志工具（结构对齐旧模块 XUtils）：同时写 Xposed 日志
 * （Vector 日志页可过滤模块包名）与 logcat。
 *
 * v1.2.9 起受「调试日志」开关控制（x_conf 键 x_log，默认关闭）：
 * 开关关闭时完全静默（含 initZygote 阶段的预期内异常），开关即时生效。
 * 惰性创建 XSharedPreferences 并在每条日志前 reload——日志调用点只有
 * 模块启动与电源键按下，频率低，reload 开销可忽略。
 */
public final class XUtils {

    private static XSharedPreferences sLogPrefs;

    private XUtils() {
    }

    /** 调试日志开关是否开启（读不到配置按关闭处理）。 */
    private static boolean logEnabled() {
        try {
            if (sLogPrefs == null) {
                sLogPrefs = new XSharedPreferences(BuildConfig.APPLICATION_ID, Prefs.FILE);
            }
            sLogPrefs.reload();
            return sLogPrefs.getBoolean(Prefs.KEY_DEBUG_LOG, Prefs.DEFAULT_DEBUG_LOG);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void xLog(String tag, String msg) {
        xLog(tag, msg, null);
    }

    public static void xLog(String tag, String msg, Throwable th) {
        if (!logEnabled()) {
            return;
        }
        XposedBridge.log(BuildConfig.APPLICATION_ID + "::" + tag + "::" + msg);
        if (th != null) {
            XposedBridge.log(th);
            Log.e(tag, msg, th);
        } else {
            Log.e(tag, msg);
        }
    }
}
