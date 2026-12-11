# 简扫 / LiteQR

[English](README.md) | 简体中文

极简、秒开、零广告、100% 离线、物理零网络权限的 Android 二维码扫描器。基于 Kotlin、Jetpack Compose（Material 3）、CameraX 与 ZXing-C++ 构建，默认支持 **英文** 与 **简体中文** 双语界面（跟随系统语言自动切换）。

起初是为了解决电脑端 Google 等账号扫码登录（`FIDO:/...` 通行密钥）的日常痛点：手机自带相机往往不转发 `FIDO:/`，微信只识别成纯文本，而应用商店里排名前列的扫码器普遍开屏慢、广告满屏。简扫严格使用 Android 官方通用 API，不绑定特定手机品牌，支持 Android 8.0+（API 26+）。

---

## 界面预览

> 以下为基于应用实际界面设计规范生成的演示截图（仅包含示例数据）。

| 极简取景页 | 通行密钥（`FIDO:/`）确认 | 链接防钓鱼警示 | 本地历史与敏感脱敏 |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/zh/01-viewfinder.png" alt="极简取景页" width="210" /> | <img src="docs/screenshots/zh/02-fido-passkey.png" alt="通行密钥确认卡片" width="210" /> | <img src="docs/screenshots/zh/03-phishing-warning.png" alt="链接防钓鱼警示卡片" width="210" /> | <img src="docs/screenshots/zh/04-history.png" alt="本地历史记录与脱敏" width="210" /> |

## 核心特性

- **打开即扫，安静克制**：纯黑启动屏无缝衔接暗色取景页，无开屏广告、无激光线、无独立设置页；底部确认卡片与历史页自适应系统深浅色。
- **三大通用唤起入口**：
  1. 桌面图标（英文默认显示「LiteQR」，中文环境显示「简扫」）；
  2. 系统下拉控制中心快捷开关（Android 标准 `TileService`，文案「Scan QR」/「扫码」）；
  3. 相册或聊天软件「分享图片」直接识别（`ACTION_SEND` `image/*`），无需先授权相机。
- **离线原生引擎（ZXing-C++）**：仅启用 QR Code 解码（不误扫邻近条形码），支持 16 KB 内存页对齐；静态图片采用 sRGB `ARGB_8888` 统一转换 + 多尺度平滑金字塔，专门优化了 Chrome / Apple 圆点风格 Passkey 码与电脑屏幕拍图。
- **全部先确认 + 安全护栏**：
  - **`FIDO:/...`（通行密钥）**：严格校验格式与长度，仅投递给经系统应用标志与官方 Google SHA-256 签名校验的 `com.google.android.gms`；优先按规范大写 `FIDO:/` 拉起，必要时单次回退小写 `fido:/`。
  - **`http(s)://`（网页链接）**：基于真实宽度「保尾截头」高亮完整主机名，拒绝全角分隔符/反斜杠等解析歧义，检出 `@` 用户信息伪装、IDN/punycode、纯 IP 和未加密 HTTP。
  - **`otpauth://` / `WIFI:`**：密码与密钥默认脱敏，点击眼睛切换明文，复制时打 Android 敏感剪贴板标记（`EXTRA_IS_SENSITIVE`）。
  - **危险伪协议拦截**：拦截 `file:`、`content:`、`javascript:`、`data:`、`intent:`，永不调用 `Intent.parseUri()`，仅允许查看与复制。
  - **常规自定义协议**：如 `tel:`（仅打开拨号盘）、`mailto:`、`sms:`、`geo:` 及其他 App 链接，卡片明示协议与原文，是否打开由用户自行决定。
- **轻量本地历史与分级隐私留存**：
  - 全局禁用 Android Auto Backup 与换机迁移（`allowBackup=false` + `dataExtractionRules`）；
  - 原生懒加载 `SQLiteOpenHelper` 单事务维护最近 100 条（去重置顶、仅右向左滑删除 + 撤销、一键清空）；
  - `FIDO:/` 原文仅留当前进程内存（误关卡片可立刻去历史补点，杀进程后自动变为「原文已清除」）；`otpauth://` 与 `WIFI:` 历史仅存脱敏摘要，绝不落盘永久密钥或明文密码。
- **双语国际化**：默认英文（`res/values/strings.xml`）+ 简体中文（`res/values-zh/strings.xml`），日期时间与历史条目均按当前系统语言动态渲染。

## 权限清单与零联网保证

APK 每次构建和发版都会通过 [scripts/verify_apk.sh](scripts/verify_apk.sh) 执行**严格白名单权限校验**：

| 权限 | 类型 | 用途 |
|---|---|---|
| `android.permission.CAMERA` | 运行时权限（唯一弹窗权限） | 实时取景扫码；拒绝后仍可使用相册选图与系统分享识图 |
| `android.permission.VIBRATE` | 普通安装权限（不弹窗） | 扫码成功时的单次轻震动确认（不受系统触摸振动关闭影响） |
| `INTERNET` / `ACCESS_NETWORK_STATE` / 存储权限 | **无（显式禁止）** | 100% 物理断网；相册选图走官方 Photo Picker，无需存储权限 |

## 明确不做（Non-Goals）

为保持极简、秒开与低维护成本，本项目刻意**不做**：设置页、生成二维码、一维条形码、应用内浏览器、链接预览/网站图标、短链展开、在线安全检测、提示音、历史搜索/筛选/收藏、广告与统计上报。

## 已知限制

- **最低系统版本**：Android 8.0（API 26）。
- **通行密钥（`FIDO:/`）跨设备授权**：依赖 Android 9+ 与系统预装的官方 Google Play 服务（`com.google.android.gms`），在无 GMS 的纯 AOSP 设备上可正常扫描、识别与展示，但无法拉起 Google 通行密钥授权弹窗。

## 下载与签名校验

> 从 GitHub Releases 下载正式版 `LiteQR-vX.Y.Z.apk` 及同目录 `.sha256` 文件后，可执行 `sha256sum -c LiteQR-vX.Y.Z.apk.sha256` 校验完整性。

官方发布包签名证书 SHA-256 指纹（用于验证 APK 来源一致性与覆盖升级安全）：

```text
6fbf7e9933e2ea0b60c09ed866f2bf14fc546d5190c43e2e9b39563d669c2829
```

## 本地构建与贡献

前置条件：JDK 21、Android SDK（Platform `36.1` + Build Tools `36.0.0`）。

### 外部贡献者 / 日常调试（无需签名配置）

```bash
# 运行单元测试
./gradlew testDebugUnitTest

# 编译并安装 Debug 版（包名带 .debug 后缀，可与正式版共存）
./gradlew installDebug
```

### 正式 Release 构建与权限门禁检查

```bash
# 无 keystore.properties 时产出未签名包 app-release-unsigned.apk；配置后自动签名产出 app-release.apk
./gradlew testDebugUnitTest assembleRelease

# 严格白名单校验 APK 权限与包名
./scripts/verify_apk.sh app/build/outputs/apk/release/app-release.apk
```

### Release PR + 三段式安全发版

工作流定义在 [.github/workflows/release.yml](.github/workflows/release.yml)，配合 [release-please-config.json](release-please-config.json) 使用：

1. **Release PR（`release-please`）**：每次有 `feat:` / `fix:` PR 合并进 `main`，机器人自动创建或更新一个 Release PR（计算 SemVer 版本号并更新 `CHANGELOG.md`）。合并该 Release PR 后自动打 `vMAJOR.MINOR.PATCH` 标签并创建 **Draft** GitHub Release（同时兼容手动推送 `v*` 标签）；
2. **Build Job**（无签名密钥、`contents: read`）：检出目标标签并校验提交在 `main` 上，执行单测、构建未签名 APK、校验权限白名单并输出 SHA-256；
3. **Sign Job**（受保护 `release` Environment，仅限 `main` 分支与 `v*` 标签、不执行仓库 Gradle 脚本）：独立复核未签名产物摘要、包名与严格权限白名单后，执行 `zipalign -f -P 16 4` 与 `apksigner sign`；
4. **Publish Job**（仅此阶段具备发布资产权限）：复核 16 KB 对齐、签名与权限白名单后生成 `.sha256`，上传到 Draft Release 并转为正式公开。

`release` Environment 需配置的 Secrets：
- `LITEQR_KEYSTORE_BASE64`：Keystore 的 Base64 内容（`base64 -i signing/liteqr-release.jks | tr -d '\n'`）
- `LITEQR_KEYSTORE_PASSWORD`：Keystore 密码
- `LITEQR_KEY_ALIAS`：密钥别名
- `LITEQR_KEY_PASSWORD`：密钥密码
- `LITEQR_EXPECTED_CERT_SHA256`（推荐）：预期签名证书 SHA-256 指纹

## 第三方许可

本项目依赖以下开源软件（均采用 Apache License 2.0）：
- [zxing-cpp](https://github.com/zxing-cpp/zxing-cpp) — Apache-2.0
- [AndroidX / Jetpack Compose / CameraX](https://developer.android.com/jetpack/androidx) — Apache-2.0

## License

Copyright 2026 KaiFan Yu (code4j). Licensed under the [Apache License 2.0](LICENSE).
