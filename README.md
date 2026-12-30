# Curtain 幕布

按电源键熄灭屏幕，系统继续运行，再按一次点亮。

## 用法

需要 Android 8.1 及以上，并已安装 Vector 或 LSPosed。

1. 在管理器中启用幕布，勾选系统框架作用域，重启设备
2. 从管理器的模块详情页打开设置，没有桌面图标
3. 确认顶部显示「已生效」，打开「启用幕布」
4. 按电源键熄灭屏幕，再按一次点亮

设置项：

- 「启用幕布」总开关，也可用快速设置磁贴控制
- 「保持系统唤醒」独立开关，勾选后息屏期间系统保持唤醒，后台继续运行
- 「调试日志」默认关闭，排查问题时打开，日志输出到管理器日志页

界面为中英双语，跟随系统语言。

## 编译

本地需要 Android SDK 与 JDK 17：

```bash
./gradlew assembleRelease
```

产物在 `app/build/outputs/apk/release/`。正式签名通过环境变量 `CURTAIN_KEYSTORE`、`CURTAIN_STORE_PASSWORD`、`CURTAIN_KEY_ALIAS`、`CURTAIN_KEY_PASSWORD` 注入，密钥文件不入库，未注入时使用 debug 签名。

也可以用 GitHub Actions 构建：push 到 `main` 生成 APK artifact，push `v*` tag 自动创建 Release 并附上签名 APK。

## 免责声明

本模块通过修改系统电源键行为实现功能，仅供个人设备在合法合规前提下使用。使用本模块带来的系统异常、数据损失、设备损坏或保修失效等一切后果，由使用者自行承担。作者不对任何直接或间接损失负责。
