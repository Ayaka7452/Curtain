# Curtain

> Fade to black, stay awake.
> An LSPosed module by **Ayaka7452**.

`Curtain` 是一个作用于**系统框架（system_server）**的 LSPosed 模块：按电源键时屏幕瞬间熄灭，但系统仍然保持运行，适合后台播放、下载、挂机等场景。再按一次电源键，屏幕瞬间点亮（与旧模块同款的 `setDisplayPowerMode` 瞬间切换，v1.2.7 起移除渐变遮罩）。

包名：`com.ayaka7452.curtain` ｜ 作者：Ayaka7452 ｜ <https://github.com/Ayaka7452>

## 实现来源

hook 侧实现（装载路径、电源键拦截、永不睡眠、配置读写）**完整对齐一个已验证可用的旧模块**（FakeScreen 类实现，源码逐行核对过）：

| 环节 | 实现 |
|---|---|
| 装载 | `initZygote(startsSystemServer)` 调 `HookImpl.main(null)`；`handleLoadPackage("android")` 后经 `AMS.systemReady` 用 system_server 真实 classLoader 再装一次 |
| 电源键 | `hookAllMethods(PhoneWindowManager, "powerPress")`，`beforeHookedMethod` 里 `setDisplayPowerMode(token, 0↔2)` + `setResult(null)`，同步执行 |
| 永不睡眠 | `PowerManagerService.isBeingKeptAwakeLocked` 返回 `true`（键 `disable_sleep`） |
| 配置 | App 侧 `getSharedPreferences("x_conf", MODE_WORLD_READABLE)` + `commit()`；hook 侧 `XSharedPreferences` + `makeWorldReadable` + 每次触发 `reload` |
| 激活检测 | hookSelf 改写 `MainActivity.getActiveVersion()` 返回模块版本号 |

在此基础上保留一处已拍板的增强：

1. **永不睡眠为独立开关**
   「保持系统唤醒」（`disable_sleep`）为独立开关，勾选即生效，与主开关（`power`）互不联动。电源键侧（v1.2.8 起）无任何附加判断，与旧模块完全一致。

## 作用域（Vector / LSPosed 必读）

hook 运行在 **system_server**，模块必须被注入系统框架才会生效：**在管理器里启用 Curtain，点「使用模块请求的作用域」（或手动勾选「系统框架」与「Curtain」）**，然后**重启设备**。

- v1.1.1 起 `xposedscope` 声明 **系统框架 + Curtain 自身**，不再是空数组：Vector/LSPosed 对空作用域的模块「启用但不注入任何进程」，导致激活检测不跑（App 显示未激活）、`MODE_WORLD_READABLE` 写配置抛 SecurityException。v1.2.0 起写法改为 `android:resource` + `string-array`（与 NFC Card Switcher 一致），管理器可一键应用。
- **legacy 作用域词汇陷阱**（v1.2.3 定位，依据 Vector 源码 `ModuleDetection.kt` 的 `swapLegacyFrameworkNames`）：Vector 对 legacy 模块（以 `xposedminversion` 声明）的作用域名**无条件互换**——legacy 的 `"android"` 映射到内部 `"system"`（system_server，管理器显示「System Framework」），legacy 的 `"system"` 反而映射到普通 `"android"` 包（显示「Android 系统」）。所以声明 system_server 必须写 `"android"`；v1.2.2 曾误写 `"system"` 导致「Android 系统」请求项出现。
- 勾选后必须**重启设备**（或 Vector 的 Soft reboot），只重启应用不够。
- `xposedminversion` 声明 93：框架会 hook 模块进程的 `ContextImpl.checkMode` / `getPreferencesDir`，让 `MODE_WORLD_READABLE` 写配置可用（LSPosed 官方 New XSharedPreferences 机制）。**前提是模块已被启用并注入**——未启用时打开 App 不弹窗（v1.2.0 起静默降级），启用模块并重启后配置即可写入。
- 与旧模块的声明差异（空数组 → 非空）是实测验证的必要修改：旧模块的空作用域在 Vector 上同样无法工作。

排查时先在主界面打开「调试日志」（默认关闭，即时生效），再到管理器日志页过滤模块包名（`com.ayaka7452.curtain::curtain::...` 格式），可看到 `package:` / `process:` 回调、`main: Hook success`、每次电源键的 `beforeHookedMethod: power is true/false` 与 `replace success`。完全没有 `package:android` 回调 = 作用域没勾系统框架；有回调但没有 `Hook success` = 类没找到；`power is false` = 配置没读到。开关关闭时模块在日志页完全静默（含 initZygote 阶段的预期内 `ClassNotFoundException`，那条无害）。

## 使用

- 环境：Android 8.1（API 27）及以上，Vector 或 LSPosed。
- 在管理器中启用 Curtain，点「使用模块请求的作用域」或手动勾选 **系统框架 + Curtain**，然后**重启设备**。
- 没有桌面图标（v1.2.2 起），从 Vector/LSPosed 管理器的模块详情页打开；设置页保留 `MODULE_SETTINGS` 入口。
- 打开 Curtain（中文名「幕布」，跟随系统语言），确认顶部 Hero 卡为「已生效」（teal + ✓），再打开「启用幕布」。模块未激活或版本不匹配时所有开关与磁贴都不可操作，避免误以为已经生效。
- 「保持系统唤醒」为独立开关（默认开启），勾选即生效，与主开关互不联动。
- 「调试日志」开关（默认关闭），控制是否向管理器日志页输出运行日志，排查问题时打开。
- 控制方式：主界面开关或快速设置磁贴。
- 主界面为 Material 3，全部文案中英双语跟随系统语言；版本号显示在关于卡，模块介绍：永不休眠却不想屏幕亮着 / Stay awake with screen off.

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
- hook 实现对齐旧模块（该实现在真机验证可用），所有作者标识、链接与署名均为 Ayaka7452。
- 无网络权限、不联网、不采集任何数据。

## License

MIT © 2026 Ayaka7452
