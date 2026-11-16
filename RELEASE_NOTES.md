# Curtain v1.2.7

移除渐变，回归旧模块的瞬间熄灭 / 点亮。

- **渐变遮罩整体移除**：v1.2.4–v1.2.6 的遮罩（窗口 / SurfaceControl 两条路径）与渐变时长设置（滑杆、恢复默认、fade_ms 配置键）全部删除，电源键回到与旧模块完全一致的 `setDisplayPowerMode` 瞬间切换，状态栏不再有不同步的问题。
- **保留已拍板的行为**：电源键放行状态机（锁屏显示中或系统已息屏时交给系统原生亮灭，锁屏状态读 PhoneWindowManager 的 `mKeyguardDelegate`）、永不睡眠独立开关。
- **死代码清理**：删除 FadeOverlay、XMain 的 Context 反射获取（遮罩专用）、Prefs 的 fade_ms 键与读写方法、主界面滑杆区块与双语 fade 文案。
