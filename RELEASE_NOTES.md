# Curtain v1.2.6

锁屏误判修复与遮罩链路诊断。

- **锁屏判断修复**：v1.2.5 的 KeyguardManager 在 system_server 内拿不到 keyguard 服务 binder，`isKeyguardShowing` 永远返回 false，锁屏界面按电源键仍会叠黑膜。本版改读 PhoneWindowManager 自身的 `mKeyguardDelegate`（系统判断锁屏的权威数据源），锁屏显示中电源键完全交给系统原生亮灭；被应用盖住锁屏（occluded）时视为应用界面，黑膜照常。
- **遮罩补 layerStack**：仿 ColorFade 原版显式设置目标显示器的 layerStack，非 0 layerStack 的设备上图层不再落到错误的屏。
- **全链路诊断日志**：遮罩建层成功 / 失败退路 / 窗口类型逐条写入 Vector 日志（`com.ayaka7452.curtain` 过滤），出问题可直接定位走了哪条路径。
