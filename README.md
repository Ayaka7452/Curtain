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

## 作用域（Vector / LSPosed 必读）

hook 运行在 **system_server**。Vector 这类现代框架按 scope 决定向哪些进程注入模块，而 `PhoneWindowManager` 等系统服务类在 zygote 阶段尚未加载，`initZygote` 里那次安装命中不了；真正生效的是 `handleLoadPackage("android")` —— **必须在管理器里勾选「系统框架」**，否则按电源键不会有任何反应。

- 模块已在 `xposedscope` 里声明推荐作用域（`system` / `android` / 模块自身）。Vector 中打开 Curtain 的作用域页，点「使用模块请求的作用域 / Use what the module asks for」即可一键勾上系统框架；也可手动勾。
- 框架不会无条件替用户自动勾选系统框架（安全设计），这一步需要确认。
- 勾选后必须**重启设备**（或 Vector 的 Soft reboot），只重启应用不够。
- `xposedminversion` 与编译用的 Xposed API 82 stub 一致；Vector 对 classic Xposed 模块没有额外版本要求。

按键 hook 主路径仍是原版的 `PhoneWindowManager.powerPress`，另补一条 Android 12+ / 厂商 ROM 的 `PowerKeyRule.onPress` 兜底；每个入口的命中数量都会写进日志。安装按 Class 身份去重，zygote 阶段若装错了类，后续拿到 system_server 的 classLoader 仍会补装。

排查时在 Vector 日志页过滤 `Curtain:`，可看到 hook 安装数量、配置文件读取结果、每次电源键触发（含主开关实际读到的值）、显示电源切换结果。若按键日志里 `enabled=false` 且 `keys=0`，说明 system_server 读不到配置；若完全没有按键日志，说明 hook 没命中当前 ROM 的电源键入口，或作用域没勾系统框架。

## 使用

- 环境：Android 8.1（API 27）及以上，Vector 或 LSPosed。
- 在管理器中启用 Curtain，作用域勾选 **系统框架**（或用「使用模块请求的作用域」），然后**重启设备**。
- 打开 Curtain，确认顶部显示「模块已生效」，再打开「启用 Curtain」。模块未生效时所有开关、滑杆与磁贴都不可操作，避免误以为已经生效。
- 「保持系统唤醒」默认开启：主开关一开即联动生效；关掉主开关则完全交还系统。
- 渐变时长可在 100–500 ms 调整，点「恢复默认」回到 220 ms。
- 可用快速设置磁贴或主界面开关控制；模块未生效时磁贴显示为不可用。
- 关闭主开关时模块会自动把显示电源还回系统，屏幕恢复正常熄屏逻辑。

## 构建

本地无需 Android Gradle 环境：push 到 `main` 会由 GitHub Actions 构建并上传 APK artifact；push `v*` tag 会额外自动创建 GitHub Release 并附上签名 APK。

```bash
./gradlew assembleRelease
```

产物：`app/build/outputs/apk/release/`。

**签名**：CI 通过仓库 Secrets（`SIGNING_KEYSTORE_BASE64` / `SIGNING_STORE_PASSWORD` / `SIGNING_KEY_ALIAS` / `SIGNING_KEY_PASSWORD`）注入正式 keystore，构建时会用 `apksigner` 校验证书指纹，指纹不符直接失败，避免误发 debug 签名的包。本地构建可传同名环境变量或 `-P` 参数；未注入时自动退回 debug key，产物仍可安装但不会用于发版。**keystore 与密码一律放在仓库外**（`.gitignore` 已覆盖 `*.jks` / `*.keystore` / `*.pem` / `*.key` / `keystore.properties` 等模式）。

Release 说明统一以 `RELEASE_NOTES.md` 为准。

## 说明

- 模块仅依赖 Android framework 与 compileOnly 的 Xposed API stub（`app/libs/api-82.jar`），不打包第三方库，也不会在 system_server 引入额外依赖。
- 代码为重新编写，实现思路参考了一个已停止维护的 Xposed 模块；所有作者标识、链接与署名均为 Ayaka7452。
- 无网络权限、不联网、不采集任何数据。

## License

MIT © 2026 Ayaka7452
