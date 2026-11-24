package com.ayaka7452.curtain;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 模块配置：文件名 x_conf，键 power / disable_sleep，
 * 以 MODE_WORLD_READABLE 打开 + commit()（xposedminversion 93 时框架 hook
 * checkMode 放行；模块未启用注入时抛 SecurityException，调用方静默降级）。
 * system_server 侧用 XSharedPreferences(APPLICATION_ID, "x_conf") 读取。
 */
public final class Prefs {

    public static final String FILE = "x_conf";

    /** 主开关：Curtain 是否启用（旧模块键名 power）。 */
    public static final String KEY_ENABLED = "power";
    /** 保持系统唤醒（永不睡眠，旧模块键名 disable_sleep）。 */
    public static final String KEY_KEEP_AWAKE = "disable_sleep";
    /** 调试日志开关（Curtain 扩展键）：开启才向管理器日志页输出运行日志。 */
    public static final String KEY_DEBUG_LOG = "x_log";

    /** 保持系统唤醒默认开启（独立开关，与主开关互不联动）。 */
    public static final boolean DEFAULT_KEEP_AWAKE = true;
    /** 调试日志默认关闭，排查问题时再打开。 */
    public static final boolean DEFAULT_DEBUG_LOG = false;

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

    public static boolean setDebugLog(Context context, boolean value) {
        return open(context).edit().putBoolean(KEY_DEBUG_LOG, value).commit();
    }
}
