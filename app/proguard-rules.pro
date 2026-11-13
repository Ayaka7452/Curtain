# Xposed 入口类必须保留，否则 LSPosed 无法加载
-keep class com.ayaka7452.curtain.XMain { *; }
-keep class com.ayaka7452.curtain.MainActivity {
    public static int getActiveVersion();
}
