package com.ayaka7452.curtain;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

import de.robv.android.xposed.XSharedPreferences;

/**
 * system_server 侧读取模块配置。
 *
 * 优先用 XSharedPreferences（LSPosed 标准通道）；若文件不可读，
 * 再用 system_server 的 Context 以 createPackageContext 兜底。
 * 不使用 makeWorldReadable()，避免把配置文件开放给所有应用。
 */
public final class XPrefs {

    private static XSharedPreferences sXPrefs;
    private static SharedPreferences sAppPrefs;

    private XPrefs() {
    }

    public static void attach(Context systemContext) {
        try {
            sXPrefs = new XSharedPreferences(BuildConfig.APPLICATION_ID, Prefs.FILE);
        } catch (Throwable ignored) {
            sXPrefs = null;
        }
        try {
            Context remote = systemContext.createPackageContext(BuildConfig.APPLICATION_ID, 0);
            sAppPrefs = remote.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE);
        } catch (Throwable ignored) {
            sAppPrefs = null;
        }
    }

    private static SharedPreferences active() {
        if (sXPrefs != null) {
            try {
                File file = sXPrefs.getFile();
                if (file != null && file.exists() && file.canRead()) {
                    sXPrefs.reload();
                    return sXPrefs;
                }
            } catch (Throwable ignored) {
                // 落到兜底通道
            }
        }
        return sAppPrefs;
    }

    public static boolean getBoolean(String key, boolean def) {
        SharedPreferences prefs = active();
        if (prefs == null) {
            return def;
        }
        try {
            return prefs.getBoolean(key, def);
        } catch (Throwable ignored) {
            return def;
        }
    }

    public static int getInt(String key, int def) {
        SharedPreferences prefs = active();
        if (prefs == null) {
            return def;
        }
        try {
            return prefs.getInt(key, def);
        } catch (Throwable ignored) {
            return def;
        }
    }
}
