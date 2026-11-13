# Curtain

> Fade to black, stay awake.
> An LSPosed module by **Ayaka7452**.

`Curtain` 是一个作用于**系统框架（android）**的 LSPosed 模块：按电源键时屏幕以快速渐变的方式变黑，但系统仍然保持运行，适合后台播放、下载、挂机等场景。再按一次电源键，屏幕以同样的渐变亮起。

包名：`com.ayaka7452.curtain` ｜ 作者：Ayaka7452 ｜ <https://github.com/Ayaka7452>

## 与原思路的两处关键改动

1. **渐变息屏 / 开屏**（默认 220 ms，可在 100–500 ms 调整）
   原做法直接调用 `SurfaceControl.setDisplayPowerMode(0/2)` 硬切，屏幕瞬间变黑。
   Curtain 在 system_server 挂一层临时黑色遮罩做 alpha 渐变：息屏先渐变到全黑、最后才关显示电源；开屏先铺满黑、点亮显示后再淡出。遮罩只在过渡期间存在，结束即移除，最终状态与系统原生一致。

2. **永不睡眠与主开关联动**
   「保持系统唤醒」只在 `Curtain` 主开关**开启**时才生效。主开关关闭时，所有 hook 完全不干预系统——屏幕按系统设置正常熄灭、系统正常休眠，不再出现「没开模块却一直亮屏」的烧屏风险。UI 上该选项也会随主开关禁用，联动关系一目了然。

## 使用

- 环境：已安装 LSPosed 的 Android 8.1（API 27）及以上设备。
- 在 LSPosed 中启用模块，作用域勾选 **系统框架（android）**，然后重启。
- 打开 Curtain，确认顶部显示「模块已激活」，再打开「启用 Curtain」。
- 可用快速设置磁贴或主界面开关控制。
- 切换主开关后按一次电源键，让显示状态与系统状态对齐。

## 构建

本地无需 Android Gradle 环境，push 到 `main` 会由 GitHub Actions 构建 release APK 并上传为 artifact。

```bash
./gradlew assembleRelease
```

产物：`app/build/outputs/apk/release/`。CI 默认使用自动生成的 debug key 签名，产物可直接安装。

正式发布请用自己的 keystore，且**不要把任何密钥放进仓库**：把 keystore 放在仓库外，通过环境变量或 CI secrets 注入，再修改 `app/build.gradle` 的 `signingConfig`。仓库的 `.gitignore` 已覆盖 `*.jks` / `*.keystore` / `*.pem` / `*.key` / `signing.properties` 等模式。

## 说明

- 模块仅依赖 Android framework 与 compileOnly 的 Xposed API stub（`app/libs/api-82.jar`），不打包第三方库，也不会在 system_server 引入额外依赖。
- 代码为重新编写，实现思路参考了一个已停止维护的 Xposed 模块；所有作者标识、链接与署名均为 Ayaka7452。
- 无网络权限、不联网、不采集任何数据。

## License

MIT © 2026 Ayaka7452
