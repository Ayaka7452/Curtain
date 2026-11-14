package com.ayaka7452.curtain;

import android.content.Context;
import android.provider.Settings;

/**
 * 系统框架 hook 是否真的生效的标记。
 *
 * 「模块自身进程被注入」不等于「system_server 被注入」。旧版仅凭 hookSelf 就显示
 * 「模块已激活」是假阳性：用户只勾了 Curtain 自己时也会显示已激活，但电源键 hook
 * 根本没装。这里由 system_server 侧写一个带开机计数的标记，App 侧读回来比对。
 *
 * 用 Settings.Global 而不是文件：system_server 没有权限写应用私有目录，
 * 而 Settings.Global 的自定义键在 system UID 下可写、普通应用可读，无需任何权限。
 * 附带 boot_count 防止模块被禁用后残留的旧值造成假阳性。
 */
public final class FrameworkState {

    private static final String KEY = "curtain_framework";
    private static final String BOOT_COUNT = "boot_count";
    /** system_server 侧内部诊断串（hook 数量、配置可读性等），App 长按状态行查看。 */
    private static final String KEY_DIAG = "curtain_diag";

    private FrameworkState() {
    }

    private static String expected(Context context) {
        int boot = -1;
        try {
            boot = Settings.Global.getInt(context.getContentResolver(), BOOT_COUNT, -1);
        } catch (Throwable ignored) {
        }
        return BuildConfig.VERSION_CODE + ":" + boot;
    }

    /** system_server 侧调用。diag 为内部诊断串，写不进去也不影响功能。 */
    public static void mark(Context context, String diag) {
        if (context == null) {
            return;
        }
        try {
            Settings.Global.putString(context.getContentResolver(), KEY, expected(context));
            if (diag != null && diag.length() > 0) {
                Settings.Global.putString(context.getContentResolver(), KEY_DIAG, diag);
            }
        } catch (Throwable ignored) {
        }
    }

    /** App 侧：读 system_server 写回的内部诊断串；没有返回 null，调用方自行处理。 */
    public static String diagnostic(Context context) {
        try {
            return Settings.Global.getString(context.getContentResolver(), KEY_DIAG);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** App 侧：版本与本次开机计数都匹配，才算系统框架 hook 已安装。 */
    public static boolean isActive(Context context) {
        try {
            String raw = Settings.Global.getString(context.getContentResolver(), KEY);
            return raw != null && raw.equals(expected(context));
        } catch (Throwable ignored) {
            return false;
        }
    }
}
