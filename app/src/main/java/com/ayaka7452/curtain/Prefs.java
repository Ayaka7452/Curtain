package com.ayaka7452.curtain;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/** 模块配置。UI 侧写入，system_server 侧只读。 */
public final class Prefs {

    public static final String FILE = "curtain_conf";

    /** 主开关：Curtain 是否启用。关掉时所有 hook 都不干预系统。 */
    public static final String KEY_ENABLED = "curtain_enabled";
    /** 保持系统唤醒（永不睡眠）。仅在主开关开启时生效。 */
    public static final String KEY_KEEP_AWAKE = "keep_awake";
    /** 息屏 / 开屏渐变时长，单位毫秒。 */
    public static final String KEY_FADE_MS = "fade_ms";

    /** 保持系统唤醒默认开启：主开关一开就联动生效，避免「开了却还是正常锁屏」。 */
    public static final boolean DEFAULT_KEEP_AWAKE = true;

    public static final int MIN_FADE_MS = 100;
    public static final int MAX_FADE_MS = 500;
    public static final int DEFAULT_FADE_MS = 220;

    private Prefs() {
    }

    public static SharedPreferences get(Context context) {
        makeWorldReadable(context);
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static void setEnabled(Context context, boolean value) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, value).commit();
        makeWorldReadable(context);
    }

    public static void setKeepAwake(Context context, boolean value) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_KEEP_AWAKE, value).commit();
        makeWorldReadable(context);
    }

    public static void setFadeMs(Context context, int value) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .edit().putInt(KEY_FADE_MS, value).commit();
        makeWorldReadable(context);
    }

    /**
     * system_server 以 system 身份运行，读不到应用私有目录里的 SharedPreferences。
     * 因此在每次写入后主动放开数据目录链与 xml 文件的 other 权限，让 XSharedPreferences
     * 能读到配置。只放开这一个配置文件所在链路，不开放其它数据。
     * SharedPreferences 写盘是「临时文件 + rename」，新文件权限会重置，所以必须每次写后重做。
     */
    public static void makeWorldReadable(Context context) {
        try {
            File dataDir = context.getDataDir();
            allow(dataDir);
            File spDir = new File(dataDir, "shared_prefs");
            allow(spDir);
            File xml = new File(spDir, FILE + ".xml");
            if (xml.exists()) {
                allow(xml);
            }
        } catch (Throwable ignored) {
            // 放权失败时 system_server 侧还有 XSharedPreferences / createPackageContext 兜底
        }
    }

    private static void allow(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        try {
            // ownerOnly=false => 追加 other 位；目录需要 o+x 才能被跨进程进入
            file.setReadable(true, false);
            file.setExecutable(true, false);
        } catch (Throwable ignored) {
        }
    }

    public static int fadeMs(SharedPreferences prefs) {
        int value = prefs.getInt(KEY_FADE_MS, DEFAULT_FADE_MS);
        return Math.max(MIN_FADE_MS, Math.min(MAX_FADE_MS, value));
    }

    public static int fadeProgress(int fadeMs) {
        return Math.max(0, Math.min(MAX_FADE_MS - MIN_FADE_MS, fadeMs - MIN_FADE_MS));
    }
}
