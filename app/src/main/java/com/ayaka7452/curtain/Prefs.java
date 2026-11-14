package com.ayaka7452.curtain;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 模块配置，对齐旧模块：文件名 x_conf，键 power / disable_sleep，
 * 以 MODE_WORLD_READABLE 打开（旧框架时代模块共享配置的标准方式），
 * 写入用 commit()。targetSdk >= 24 的系统上打开该模式会抛 SecurityException，
 * 由 MainActivity / CurtainTile 捕获并提示（与旧模块行为一致）。
 * system_server 侧用 XSharedPreferences(APPLICATION_ID, "x_conf") 读取。
 */
public final class Prefs {

    public static final String FILE = "x_conf";

    /** 主开关：Curtain 是否启用（旧模块键名 power）。 */
    public static final String KEY_ENABLED = "power";
    /** 保持系统唤醒（永不睡眠，旧模块键名 disable_sleep）。 */
    public static final String KEY_KEEP_AWAKE = "disable_sleep";
    /** 息屏 / 开屏渐变时长，单位毫秒（Curtain 扩展键）。 */
    public static final String KEY_FADE_MS = "fade_ms";

    /** 保持系统唤醒默认开启：主开关一开就联动生效。 */
    public static final boolean DEFAULT_KEEP_AWAKE = true;

    public static final int MIN_FADE_MS = 100;
    public static final int MAX_FADE_MS = 500;
    public static final int DEFAULT_FADE_MS = 220;

    @SuppressWarnings("deprecation")
    public static SharedPreferences open(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_WORLD_READABLE);
    }

    public static boolean setEnabled(Context context, boolean value) {
        return open(context).edit().putBoolean(KEY_ENABLED, value).commit();
    }

    public static boolean setKeepAwake(Context context, boolean value) {
        return open(context).edit().putBoolean(KEY_KEEP_AWAKE, value).commit();
    }

    public static boolean setFadeMs(Context context, int value) {
        return open(context).edit().putInt(KEY_FADE_MS, value).commit();
    }

    public static int fadeMs(SharedPreferences prefs) {
        int value = prefs.getInt(KEY_FADE_MS, DEFAULT_FADE_MS);
        return Math.max(MIN_FADE_MS, Math.min(MAX_FADE_MS, value));
    }

    public static int fadeProgress(int fadeMs) {
        return Math.max(0, Math.min(MAX_FADE_MS - MIN_FADE_MS, fadeMs - MIN_FADE_MS));
    }
}
