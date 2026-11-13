package com.ayaka7452.curtain;

import android.content.Context;
import android.content.SharedPreferences;

/** 模块配置。UI 侧与 system_server 侧共用同一份键值定义。 */
public final class Prefs {

    public static final String FILE = "curtain_conf";

    /** 主开关：Curtain 是否启用。关掉时所有 hook 都不干预系统。 */
    public static final String KEY_ENABLED = "curtain_enabled";
    /** 保持系统唤醒（永不睡眠）。仅在主开关开启时生效。 */
    public static final String KEY_KEEP_AWAKE = "keep_awake";
    /** 息屏 / 开屏渐变时长，单位毫秒。 */
    public static final String KEY_FADE_MS = "fade_ms";

    public static final int MIN_FADE_MS = 100;
    public static final int MAX_FADE_MS = 500;
    public static final int DEFAULT_FADE_MS = 220;

    private Prefs() {
    }

    public static SharedPreferences get(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static int fadeMs(SharedPreferences prefs) {
        int value = prefs.getInt(KEY_FADE_MS, DEFAULT_FADE_MS);
        return Math.max(MIN_FADE_MS, Math.min(MAX_FADE_MS, value));
    }

    public static int fadeProgress(int fadeMs) {
        return Math.max(0, Math.min(MAX_FADE_MS - MIN_FADE_MS, fadeMs - MIN_FADE_MS));
    }
}
