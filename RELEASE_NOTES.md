# Curtain v1.2.3

修正作用域声明词汇（v1.2.2 方向写反了）。

- **「Android 系统」请求项修复**：对照 Vector 源码（`ModuleDetection.kt` 的 `swapLegacyFrameworkNames`）确认，Vector 对 legacy 模块声明的作用域名无条件互换——`"android"` 才对应 system_server（显示「System Framework」），`"system"` 会被映射成普通 Android 系统包。v1.2.2 把声明从 `"android"` 改成 `"system"` 恰好反了，本版改回 `"android" + Curtain 自身`
- hook 代码经全量检查无需改动：Vector legacy 兼容层对 system_server 的回调 packageName 就是 `"android"`，与现有判断一致
- 其余与 v1.2.2 一致（无桌面图标、版本号在关于卡）

环境：Vector 或 LSPosed。启用模块 → 「使用模块请求的作用域」（或手动勾「系统框架 + Curtain」）→ 重启设备 → 从管理器打开设置页 → 确认顶部 Hero 卡为「已生效」→ 开启「启用幕布」。
