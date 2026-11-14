# Curtain v1.1.1

真机实测 v1.1.0 弹「写入配置被限制」且显示「未激活」，定位到根因并修复。

- 根因：照抄旧模块的**空作用域数组**在 Vector/LSPosed 上意味着「启用但不注入任何进程」（含模块自身），激活检测与配置写入机制全部依赖注入，因此同时失效
- 作用域声明改为「系统框架（system / android）+ Curtain 自身」，启用模块时点「使用模块请求的作用域」即可一键勾齐，重启设备生效
- 弹窗本身是框架设计使然：`MODE_WORLD_READABLE` 写配置依赖框架 hook 模块进程（`xposedminversion` 93 的 New XSharedPreferences 机制），模块启用并重启后弹窗消失、写入成功
- 配置写入、hook 实现与 v1.1.0 一致，无代码改动

环境：Vector 或 LSPosed。启用模块 → 「使用模块请求的作用域」（或手动勾「系统框架 + Curtain」）→ 重启设备 → 确认顶部「模块已生效」→ 开启「启用 Curtain」。
