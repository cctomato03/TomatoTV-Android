# 番茄TV（Android 版）

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_foreground.png" width="128" alt="番茄TV">
</p>

番茄TV 的 Android 原生版本：本地与网络文件管理器 + 全格式媒体播放器，是同级目录 `../TomatoTV`（HarmonyOS NEXT 版）的功能对等移植。

- 应用名：**番茄TV**｜包名：`com.cctomato.tv`｜版本：1.9.0（versionCode 1000900）
- 设计：**Material Design 3**（Jetpack Compose + Material 3）
- 系统：**Android 9 及以上**（minSdk 28，targetSdk 35）
- 播放核心：**mpv**（`dev.jdtech.mpv:libmpv:0.4.1`，含 libmpv / FFmpeg / libass）
- 设备：手机、平板、大屏 / 遥控器（横屏宽屏布局 + D-Pad 按键）

## 功能

| 模块 | 能力 |
|---|---|
| 存储库 | 本机目录（SAF 授权）、WebDAV、SMB（smbj）、FTP / FTPS（commons-net）；首页来源卡片、继续播放、播放历史、播放本机文件 |
| 浏览 | 面包屑、排序（名称/大小/时间 升降序）、列表/网格（断点列数）、下拉刷新、目录历史与滚动恢复、空/错/权限三态、图片缩略图（LRU 内存缓存） |
| 预览 | 文本（编码探测、4MB/4000 行上限）、图片（缩放/双击/EXIF 方向校正/相邻预取/复制作者链接）、PDF / DOCX / XLSX / PPTX 离线渲染（64MB 上限、错误重试）、文件信息与系统打开 |
| 视频 | mpv 播放；播放列表菜单；倍速 0.5–3x；音轨/字幕切换（内嵌 + 外挂 SRT/ASS/VTT/SUP + 选择本地字幕 + 默认字幕策略）；手势 seek / 亮度 / 音量；自动横屏；自动连播；M2TS/TS 时长回退；IPTV 分组节目单（遥控换台）；hideToolbar |
| 音频 | 当前目录播放列表、封面（模糊背景 + 主色）、主界面滚动歌词、音频信息面板、进度、上一首/下一首、播放模式（列表/单曲/随机，洗牌队列）、在线歌词（LRCLIB + 网易云）、后台播放（MediaSession 通知）、远程流式元数据 |
| 流媒体 | HTTP(S)/RTSP/RTMP/UDP 地址校验、协议快捷 chip、最近 10 条链接 |
| IPTV | m3u / m3u8 / txt 解析、分组、EPG 台标（含模糊匹配）、播放记录、扫码填写 |
| 扫码填写 | 局域网 HTTP 服务（8765–8785，一次性 token）+ 二维码（zxing） |
| 缓存 | 远程缓存统计、按来源清理、清理全部、LRU |
| 设置 | 自动连播、音频模式、历史上限、强制大屏布局、默认模块、IPTV/EPG 地址（弹层编辑 + 扫码）、缓存、关于/许可 |
| 大屏 / 遥控器 | 断点布局（`ui/Layout.kt`）、焦点高亮与默认焦点（`ui/components/Focus.kt`）、侧栏常驻、视频/图片 DPAD |
| 安全 | Keystore AES-GCM 存密码、日志脱敏、路径越界防护、TLS 默认校验、WebView 离线预览隔离 |

## 构建

```bash
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # 纯逻辑单元测试
```

环境：JDK 17+/21、Android SDK platform 35、Gradle 8.11.1（wrapper 已带）。详见 [docs/BUILD.md](docs/BUILD.md)。

## CI / 自动发布

`.github/workflows/ci.yml` 在每次 `push` 时运行单元测试并构建 Debug / Release APK，随后创建 GitHub Release 并上传 APK（tag 为 `build-<run_number>`）；PR 只运行测试与构建，不创建 Release。

## 文档

- [docs/ANDROID-DESIGN.md](docs/ANDROID-DESIGN.md) — 架构、模块与数据流
- [docs/DEVIATIONS.md](docs/DEVIATIONS.md) — 与 HarmonyOS 版的差异、已知限制
- [docs/BUILD.md](docs/BUILD.md) — 构建、测试与冒烟
- [docs/PRIVACY.md](docs/PRIVACY.md) — 隐私说明
- [docs/THIRD-PARTY-NOTICES.md](docs/THIRD-PARTY-NOTICES.md) — 第三方组件与许可

## 许可

应用整体按 **GPL-3.0-or-later** 发布（播放核心 libmpv 二进制为 GPL-3.0-or-later）。页面素材（LOGO 等）来自 HarmonyOS 版 `design/`。
