package com.ayaka7452.curtain;

import android.util.Log;

import de.robv.android.xposed.XposedBridge;

/**
 * 框架内日志工具，实现完全对齐旧模块（me.neversleep.plusplus）的 XUtils：
 * 同时写 Xposed 日志（Vector 日志页可过滤模块包名）与 logcat。
 */
public final class XUtils {

    private XUtils() {
    }

    public static void xLog(String tag, String msg) {
        xLog(tag, msg, null);
    }

    public static void xLog(String tag, String msg, Throwable th) {
        XposedBridge.log(BuildConfig.APPLICATION_ID + "::" + tag + "::" + msg);
        if (th != null) {
            XposedBridge.log(th);
            Log.e(tag, msg, th);
        } else {
            Log.e(tag, msg);
        }
    }
}
