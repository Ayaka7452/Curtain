package com.ayaka7452.curtain;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XSharedPreferences;

/**
 * system_server 侧读取模块配置。
 *
 * 主通道：直接解析 SharedPreferences 的 xml 文件（带 mtime 缓存），不依赖 XSharedPreferences
 *         在不同 ROM 上的行为，也能避开频繁 reload 的开销。
 * 兜底：XSharedPreferences -> createPackageContext 得到的 SharedPreferences。
 * 模块 UI 侧在每次写入后会放开该文件链路的 other 权限，见 {@link Prefs#makeWorldReadable}。
 */
public final class XPrefs {

    private static final String PKG = BuildConfig.APPLICATION_ID;
    private static final Pattern TAG = Pattern.compile("<(boolean|int|long|float)\\s+([^>]*)/>");
    private static final Pattern ATTR_NAME = Pattern.compile("name=\"([^\"]*)\"");
    private static final Pattern ATTR_VALUE = Pattern.compile("value=\"([^\"]*)\"");

    private static XSharedPreferences sXPrefs;
    private static SharedPreferences sAppPrefs;
    private static File sFile;
    private static long sStamp = -1;
    private static long sLastRefreshAt;
    private static long sLastReload;
    private static String sLastParsedState;
    private static final Map<String, String> CACHE = new HashMap<>();

    private XPrefs() {
    }

    /** 不依赖 Context，在 handleLoadPackage("android") 时立即调用。 */
    public static synchronized void init() {
        try {
            sXPrefs = new XSharedPreferences(PKG, Prefs.FILE);
            try {
                sXPrefs.makeWorldReadable();
            } catch (Throwable ignored) {
                // system_server 未必有权限 chmod，模块自身进程已经放过权
            }
            sXPrefs.reload();
        } catch (Throwable ignored) {
            sXPrefs = null;
        }
        sFile = findFile();
    }

    /** 拿到系统 Context 后的补充兜底通道。 */
    public static synchronized void attach(Context systemContext) {
        if (sXPrefs == null && sFile == null) {
            init();
        }
        try {
            Context remote = systemContext.createPackageContext(PKG, 0);
            sAppPrefs = remote.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE);
        } catch (Throwable ignored) {
            sAppPrefs = null;
        }
    }

    private static File findFile() {
        String[] roots = {
                "/data/data/" + PKG,
                "/data/user/0/" + PKG,
                "/data/user_de/0/" + PKG
        };
        for (String root : roots) {
            File f = new File(root + "/shared_prefs/" + Prefs.FILE + ".xml");
            if (f.exists() && f.canRead()) {
                return f;
            }
        }
        if (sXPrefs != null) {
            try {
                File f = sXPrefs.getFile();
                if (f != null && f.exists() && f.canRead()) {
                    return f;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * zygote 路径下 handleLoadPackage("android") 可能永远不回调，
     * 此时配置读取必须能自举，不能依赖 XMain 先调用 init()。
     */
    private static synchronized void ensureInit() {
        if (sXPrefs == null && sFile == null) {
            init();
        }
    }

    /** 配置文件变动时才重新解析，避免每次 hook 调用都做 IO。 */
    private static synchronized void refresh() {
        ensureInit();
        File f = sFile;
        if (f == null || !f.exists() || !f.canRead()) {
            f = findFile();
            sFile = f;
            sStamp = -1;
        }
        if (f == null) {
            return;
        }
        long stamp = f.lastModified() * 31L + f.length();
        long now = android.os.SystemClock.uptimeMillis();
        // mtime 精度 / 文件长度都不变时（例如 220 -> 230），最多 1 秒也会强制重读一次
        if (stamp == sStamp && now - sLastRefreshAt < 1000) {
            return;
        }
        sStamp = stamp;
        sLastRefreshAt = now;
        CACHE.clear();
        try {
            byte[] bytes = readAll(f);
            Matcher tags = TAG.matcher(new String(bytes, "UTF-8"));
            while (tags.find()) {
                String attrs = tags.group(2);
                Matcher name = ATTR_NAME.matcher(attrs);
                Matcher value = ATTR_VALUE.matcher(attrs);
                if (name.find() && value.find()) {
                    CACHE.put(name.group(1), value.group(1));
                }
            }
        } catch (Throwable ignored) {
        }
        // 只在解析结果变化时打日志，避免 powerPress 每次调用都刷屏
        String enabled = CACHE.get(Prefs.KEY_ENABLED);
        String state = enabled + "/" + CACHE.size();
        if (!state.equals(sLastParsedState)) {
            sLastParsedState = state;
            XposedBridge.log("Curtain: prefs parsed, enabled=" + enabled
                    + ", keys=" + CACHE.size() + ", file=" + f.getAbsolutePath());
            if (CACHE.isEmpty()) {
                XposedBridge.log("Curtain: WARNING prefs xml is empty or unreadable, "
                        + "main switch will stay OFF");
            }
        }
    }

    /** 诊断信息：配置文件是否找得到、读得到，主开关实际读到了什么值。 */
    public static synchronized String describe() {
        refresh();
        File f = sFile != null ? sFile : findFile();
        return "file=" + (f == null ? "null" : f.getAbsolutePath())
                + " exists=" + (f != null && f.exists())
                + " readable=" + (f != null && f.canRead())
                + " keys=" + CACHE.size()
                + " enabled=" + CACHE.get(Prefs.KEY_ENABLED)
                + " xprefs=" + (sXPrefs != null);
    }

    private static byte[] readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static SharedPreferences fallback() {
        if (sXPrefs != null) {
            try {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - sLastReload > 300) {
                    sXPrefs.reload();
                    sLastReload = now;
                }
                File f = sXPrefs.getFile();
                if (f != null && f.exists() && f.canRead()) {
                    return sXPrefs;
                }
            } catch (Throwable ignored) {
            }
        }
        return sAppPrefs;
    }

    public static boolean getBoolean(String key, boolean def) {
        refresh();
        String raw = CACHE.get(key);
        if (raw != null) {
            return Boolean.parseBoolean(raw);
        }
        SharedPreferences prefs = fallback();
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
        refresh();
        String raw = CACHE.get(key);
        if (raw != null) {
            try {
                return Integer.parseInt(raw);
            } catch (NumberFormatException ignored) {
            }
        }
        SharedPreferences prefs = fallback();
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
