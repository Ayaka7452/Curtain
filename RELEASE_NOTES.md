# Curtain v1.2.2

作用域声明精简与桌面图标移除。

- **作用域去掉「Android 系统」**：推荐作用域改为「系统框架（system_server）+ Curtain 自身」，管理器不再出现「Android 系统」请求项；hook 逻辑不变（勾选系统框架后框架仍以 `android` 包名回调）。作用域仍不可为空，空作用域在 Vector 上不注入
- **去掉桌面图标**：不再在桌面显示入口，从 Vector/LSPosed 管理器的模块详情页打开设置页（保留 `MODULE_SETTINGS` 入口）
- 快速设置磁贴、功能与上一版一致

环境：Vector 或 LSPosed。启用模块 → 「使用模块请求的作用域」（或手动勾「系统框架 + Curtain」）→ 重启设备 → 从管理器打开设置页 → 确认顶部 Hero 卡为「已生效」→ 开启「启用幕布」。
