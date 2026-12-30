# 构建与运行

## 环境要求

- JDK 17 或 21（本工程用 JDK 21 验证）
- Android SDK：platform android-35、build-tools 35.0.0
- Gradle 8.11.1（仓库自带 wrapper，也可用本机 Gradle 8.11.1）
- 首次构建需联网下载依赖（libmpv AAR 约 44MB，来自 Maven Central）

## 配置 SDK 路径

`local.properties`：

```properties
sdk.dir=C:/Android/sdk
```

（该文件为机器本地配置，不应提交到版本库。）

## 构建

```bash
# Windows（Git Bash / PowerShell 均可）
./gradlew :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

release 构建：

```bash
./gradlew :app:assembleRelease
```

## 单元测试

```bash
./gradlew :app:testDebugUnitTest
```

覆盖：文件类型判定、路径规范化/越界、目录优先排序、格式化、WebDAV 207 解析、HTTP Range、
M2TS PCR 时长（188/192 包）、IPTV m3u/txt 解析、LRC 解析与高亮、设置校验、来源地址生成、
断点布局列数/焦点判定、`SafeLink.firstUrlAnyScheme`、EPG 名称模糊匹配、随机播放洗牌队列、
扫码表单解码（`+` → 空格）、EXIF 方向变换/采样率、IPTV 分组回退、IPTV CRLF/重复去重/2 万频道大列表、大 EPG 仅解析频道与自闭合频道、TV 设备焦点判定（共 24 个测试方法）。

## 安装与冒烟

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.cctomato.tv/.MainActivity
```

冒烟路径：

1. 首页空态 →「添加存储」→ 选择类型（本机/WebDAV/SMB/FTP）→ 填写/选择 → 保存。
2. 首页来源卡片 → 浏览 → 目录/文件 → 视频/音频/图片/文本/PDF/Office 预览。
3. 存储库右上角「播放本机文件」→ 选择视频/音频。
4. 流媒体页输入地址 → 打开播放；IPTV 设置播放列表地址 → 刷新 → 播放频道。
5. 设置页修改选项、缓存管理清理。
6. 大屏（≥840dp）或开启「强制大屏布局」→ 左侧导航与多列卡片；扫码填写。

## 模拟器说明

- 本机 AVD `TomatoApi30`（API 30，x86_64）。libmpv AAR 含 x86_64 ABI，可安装运行。
- 模拟器性能有限，mpv 会回退软解；4K 播放请以真机为准。
- 部分 API 30 系统镜像的 DocumentsUI 在极小分辨率（320×640）下无法进入子目录，属于系统选择器行为，不是应用问题。

## 签名

Release 签名配置在 `app/build.gradle.kts` 中读取，支持两种来源（环境变量优先）：

1. **本地**：在工程根目录创建 `keystore.properties`（已加入 `.gitignore`，不入库），格式见 `keystore.properties.example`：

   ```properties
   storeFile=keystore/release.jks
   storePassword=<你的密钥库密码>
   keyAlias=tomatotv
   keyPassword=<你的密钥密码>
   ```

2. **CI**：通过 GitHub Secrets 注入环境变量 `RELEASE_KEYSTORE_PATH`（由 `RELEASE_KEYSTORE_BASE64` 解码得到）、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`。

若既没有 `keystore.properties` 也没有环境变量，`assembleRelease` 会回退为未签名构建（`app-release-unsigned.apk`）；配置后产物为已签名的 `app-release.apk`，可用 `apksigner verify --print-certs` 校验。

> 密钥库与密码不要提交到仓库；请妥善保管，丢失后无法升级已安装的同一应用。

## GitHub Actions（CI / Release）

工作流位于 `.github/workflows/ci.yml`，在以下时机触发：

- 每次 `push`（任意分支）：运行单元测试 → 构建 Debug/Release APK → 创建 GitHub Release 并上传 APK；
- Pull Request：运行单元测试与构建（不创建 Release）；
- 手动 `workflow_dispatch`。

若仓库配置了签名 Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`），Release APK 会自动签名并校验；否则回退为未签名 APK。

产物命名：`TomatoTV-Android-<版本号>-debug.apk`、`TomatoTV-Android-<版本号>-release-signed.apk`（或 `-release-unsigned.apk`）、`SHA256SUMS.txt`，版本号取自 AGP 生成的 `output-metadata.json` 中的 `versionName`（当前为 `1.9.0`）；Release tag 为 `build-<run_number>`。

## 常见问题

- **`compileSdk 36/37` 报错**：本工程固定 compileSdk 35 与 libmpv 0.4.1；不要升级到需要更高 compileSdk 的 libmpv 版本。
- **Gradle 下载慢**：可配置镜像仓库，但 libmpv 只发布在 Maven Central（`repo1.maven.org`）。
- **APK 体积大**：debug APK 约 140MB，因为 libmpv 含 4 个 ABI 的原生库；release 可按需保留 `arm64-v8a`/`armeabi-v7a`/`x86_64`。
