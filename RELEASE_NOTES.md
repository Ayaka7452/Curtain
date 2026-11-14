# Curtain v1.1.0

按用户要求，模块实现完整重写，与已验证可用的旧模块（FakeScreen 类实现）逐行对齐。

- hook 装载路径与旧模块一致：`initZygote`（startsSystemServer）+ `handleLoadPackage("android")`（系统框架）双入口，`AMS.systemReady` 后用 system_server 真实 classLoader 安装电源键 hook
- 配置读取与旧模块一致：`XSharedPreferences("x_conf")` + `makeWorldReadable` + 每次触发 `reload`；配置键名沿用 `power` / `disable_sleep`（新增 `fade_ms`）
- 配置写入与旧模块一致：`getSharedPreferences("x_conf", MODE_WORLD_READABLE)` + `commit()`，被系统拒绝时弹窗提示（可忽略继续）
- 电源键拦截与旧模块一致：`PhoneWindowManager.powerPress` 同步拦截，`setDisplayPowerMode` 0↔2 切换后 `setResult(null)`
- 移除自研兜底：多入口 hook、去抖、正则解析配置、目录放权、Settings.Global 自检、诊断回写全部删除
- 激活检测回归旧模块方式：hookSelf 改写 `getActiveVersion()`；未激活时界面控件与磁贴锁定
- 渐变息屏 / 开屏保留（默认 220 ms，100–500 ms 可调，支持恢复默认），遮罩不可用时降级为旧模块的瞬间切换

环境：Vector 或 LSPosed。启用模块 → 作用域勾选「系统框架」→ 重启设备。
