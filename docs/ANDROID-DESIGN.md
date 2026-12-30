# 番茄TV Android 版 — 架构与实现说明

## 概览

- 语言：Kotlin 2.0.21；UI：Jetpack Compose + Material 3（BOM 2024.10.01）
- 构建：Gradle 8.11.1 + AGP 8.7.3；minSdk 28（Android 9）、target/compileSdk 35
- 播放核心：libmpv（`dev.jdtech.mpv:libmpv:0.4.1`）
- 包名：`com.cctomato.tv`；应用名：番茄TV

## 模块

```
app/src/main/java/com/cctomato/tv/
├── TomatoApp.kt / MainActivity.kt     应用入口（AppContainer 初始化、edge-to-edge）
├── app/AppContainer.kt                应用级容器（stores/repository/cache）
├── model/                             FileSource、FileEntry、FileKinds、AppSettings、MediaTypes、HistoryModels
├── util/                              Fmt、PathGuard、RangeHeader、Encoding、IptvParser、Epg、Lyrics、MpegTsDuration、QrCode、SafeLink、Logging、ImageDecoder、ImageMemoryCache、ThumbnailService、FileOpener、ShuffleQueue
├── data/
│   ├── fs/                            FileSystemClient、LocalFs(SAF)、WebDavFs/WebDavXml、SmbFs(smbj)、FtpFs(commons-net)
│   ├── cache/RemoteCache.kt           远程缓存（data/meta.json/index.json、LRU、完整性校验、并发去重）
│   ├── repo/FileRepository.kt         来源→client 缓存、物化、playable（本机回环代理）
│   └── store/                         SecretStore(Keystore)、SettingsStore、SourceStore、HistoryStores
├── server/                            LanAddress、MediaStreamServer(NanoHTTPD)、PairingServer(NanoHTTPD)、PairingFormCodec
├── media/                             MpvEngine、MediaMetadata、RepositoryMediaDataSource
├── playback/                          AudioPlaybackService（前台服务 + MediaSession + 通知）、AudioSession（队列/模式/洗牌）
└── ui/                                Theme、AppShell、Routes、Layout、components（含 Focus）、各页面
```

## 数据流

1. `TomatoApp.onCreate` → `AppContextHolder.install(this)` → `AppContainer.attach(context)`：初始化 Keystore、设置、来源、历史、缓存与仓库。
2. 页面通过 `AppContainer.get()` 访问数据层，IO 一律在 `Dispatchers.IO`，UI 只用 Compose 状态。
3. `FileRepository`：
   - `list/stat/test`：按来源类型创建 `LocalFs/WebDavFs/SmbFs/FtpFs`，按 sourceId 缓存并支持 `invalidate`。
   - `materializeToPath`：本机返回 content URI；远程下载到 `RemoteCache` 并返回本地路径。
   - `playable`：把 `FileSystemClient` 注册到 `MediaStreamServer`，返回 `http://127.0.0.1:<port>/stream/<token>/<path>` 给 mpv。
4. `MediaStreamServer`：NanoHTTPD，Range/206/416，单次响应 64MB，4MB 分块从 `readRange` 读取；仅监听回环。
5. `MpvEngine`：封装 libmpv 静态 API，`StateFlow<MpvSnapshot>` 暴露播放状态；视频页绑定 SurfaceView，音频页不绑 Surface。
6. `SettingsStore.revision: StateFlow<Int>`：每次保存设置自增；`AppShell`/`HomeScreen`/`IptvScreen` 收集后重算断点、强制大屏布局与 IPTV 地址，替代显式刷新。
7. 图片链路：`ThumbnailService`（LRU 60、并发 2、192px）与 `ImageMemoryCache`（LRU 6、相邻预取）统一调用 `ImageDecoder`（最长边采样 + EXIF 方向校正）；远程图先经 `RemoteCache` 物化，不为解码重复回源。
8. 音频链路：`AudioSession` 持有队列/索引/元数据/歌词；远程元数据经 `RepositoryMediaDataSource`（`FileRepository.readRange` 随机读）交给 `MediaMetadataRetriever`，失败回退缓存物化；随机播放用 `ShuffleQueue`（Fisher-Yates，不含当前曲）。

## UI 结构

- `Layout`（`ui/Layout.kt`）：断点 `SM/MD/LG/TV`，`gridColumns`/`listLanes`/`cardColumns`/`isWide`/`focusDriven`；`forceTvLayout` 仅在 ≥840dp 生效。
- `AppShell`：窄屏底部 `NavigationBar`（存储库/流媒体/IPTV/设置），宽屏（≥840dp）左侧 `NavigationRail` 在普通二级页面常驻；视频/音频/图片为沉浸页，隐藏导航栏。`TAB_CHANGED` 事件立即切换 Tab，退出时 `container.shutdown()`。
- `HomeScreen`：来源卡片（点击/长按菜单/更多菜单：编辑/复制/删除，`forceTvLayout` 下焦点高亮与首项默认焦点）、继续播放、播放历史 BottomSheet、播放本机文件（SAF OpenDocument）、添加存储 FAB。
- `BrowseScreen`：面包屑、视图切换、排序、刷新（Toast“已刷新”）、项数与排序标签、下拉刷新、加载/空/错误/权限四态、目录快照恢复滚动、图片缩略图（`ThumbnailService`）。
- `SourceEditScreen`：按类型动态字段、校验、测试连接、保存/删除、SAF 选目录、扫码填写（大屏）。
- 预览：文本（编码探测、4MB/4000 行上限）、图片（HorizontalPager + 手势 + EXIF 方向 + 相邻预取 + 复制作者链接 + 遥控左右/确认键）、PDF/Office（WebView 离线渲染、64MB 上限、错误重试、系统外部打开）、文件信息（系统打开）。
- 播放：视频（SurfaceView + 控制栏自动隐藏 + 手势 seek/亮度/音量 + 倍速/音轨/字幕/选择本地字幕/默认字幕策略 + 播放列表菜单 + IPTV 分组节目单 + hideToolbar）、音频（封面模糊背景 + 主色 + 主界面滚动歌词 + 信息面板 + 播放列表 + 后台通知）。
- 流媒体（协议 chip、最近链接回填、扫码）/ IPTV（设置响应式、EPG 优先、分组、记录、扫码）/ 设置（分区、弹层编辑、扫码、缓存摘要）/ 缓存（按来源清理 + 清空全部）：见对应 Screen。

## 路由

Classic Navigation Compose 字符串路由，参数 URL 编码：

```
library / stream / iptv / settings
browse?sourceId=&path=
sourceEdit?sourceId=&type=&isNew=
textPreview?sourceId=&path=&name=&size=
docPreview?sourceId=&path=&name=&kind=&size=
fileInfo?sourceId=&path=&name=&size=
imageViewer?sourceId=&path=&name=&size=
video?sourceId=&path=&name=&size=&streamUrl=&hideToolbar=&iptv=&pickedLocal=
audio?sourceId=&path=&name=&size=
cache
```

## 关键行为对齐

- 目录排序：目录优先，6 种排序（名称/大小/时间升降序），中文使用 `Collator(Locale.CHINA)`。
- 目录历史：最多 32 层快照，面包屑/返回命中快照直接恢复列表与滚动位置，不重新请求。
- 视频播放完：默认自动连播同目录下一部（设置可关）；视频列表按名称升序（对齐鸿蒙）。
- 音频播放模式：列表循环 / 单曲循环 / 随机；随机使用洗牌队列，切歌立即清空旧元数据，token 防止旧异步任务覆盖；单曲循环重播当前曲。
- 图片查看器：右下角链接按钮与信息弹层“复制链接”均为复制作者链接到剪贴板（作者→版权→描述→备注），不再直接打开外部应用。
- IPTV：`epgUrl` 设置优先于 m3u 头部 `x-tvg-url`；记录 key=`iptv|url`、`hideToolbar=true`；空分组显示“未分类”。
- 设置项与鸿蒙版字段一一对应（`AppSettings` 完全相同），并保留 `settingsVersion` 迁移。
- 缓存路径与命名：`cacheDir/remote/<sourceId>/<sha256(path)>/{data,meta.json}` + `index.json`。

## 测试

`app/src/test/java/com/cctomato/tv/LogicTest.kt` 覆盖纯逻辑（24 个测试方法，含断点布局、`SafeLink.firstUrlAnyScheme`、EPG 模糊匹配与大 EPG 解析、洗牌队列、扫码表单解码、EXIF 方向/采样、IPTV 分组回退与去重/大列表、TV 设备焦点判定），详见 `docs/BUILD.md`。
