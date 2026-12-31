# Android 版与 HarmonyOS 版的差异与已知限制

本文件记录 Android 版（`TomatoTV-Android`）相对 HarmonyOS 版（`../TomatoTV`）的功能对应、实现差异、合理偏差与待验证项。

## 1. 功能对等清单

| 领域 | HarmonyOS 版 | Android 版 | 状态 |
|---|---|---|---|
| 四个一级模块（存储库/流媒体/IPTV/设置） | `pages/Index.ets` + 四个 Tab | `ui/AppShell.kt` + NavigationBar/Rail | ✅ 对等 |
| 首页来源卡片、继续播放、播放历史、本机文件播放 | `HomePage.ets` | `ui/home/HomeScreen.kt` | ✅ 对等 |
| 添加/编辑存储（本机/WebDAV/SMB/FTP/FTPS） | `SourceEditPage.ets` | `ui/source/SourceEditScreen.kt` | ✅ 对等 |
| 本机目录 | Picker + 持久化授权 + `fileIo` | SAF `OpenDocumentTree` + `takePersistableUriPermission` + `DocumentFile` | ✅ 对等 |
| WebDAV | OkHttp 风格 PROPFIND + 207 XML | OkHttp PROPFIND + `WebDavXml` | ✅ 对等 |
| SMB | 自研 SMB2.1 + NTLMv2 | `com.hierynomus:smbj:0.13.0`（SMB2/3、NTLMv2、域） | ✅ 对等且更强 |
| FTP/FTPS | 自研，仅隐式 TLS(990) | Apache Commons Net，隐式 TLS(990) + 显式 AUTH TLS(21) | ✅ 对等且更强 |
| 目录浏览（面包屑/排序/列表网格/刷新/四态/历史恢复） | `BrowsePage.ets` | `ui/browse/BrowseScreen.kt` + `ui/Layout.kt`（断点列数） | ✅ 对等 |
| 缩略图与图片查看器（缩放/双击/信息/作者链接） | `ThumbnailService` + `ImageViewerPage.ets` | `util/ThumbnailService.kt` + `util/ImageMemoryCache.kt` + `util/ImageDecoder.kt`（EXIF 方向）+ `ui/image/ImageViewerScreen.kt` | ✅ 对等 |
| 文本预览（编码探测、4MB/4000 行上限） | `TextPreviewPage.ets` | `ui/preview/TextPreviewScreen.kt` + `Encoding.kt` | ✅ 对等 |
| PDF/Office 离线预览 | 离线 pdf.js/docx-preview/SheetJS/pptx-preview + 拦截注入 | 复用同一套离线资源 + WebView `shouldInterceptRequest`；pdf.js 换用 2.16.105 legacy 构建以兼容旧系统 WebView；64MB 上限、主框架错误回调与重试 | ✅ 对等 |
| 文件信息 + 系统打开 | `FileInfoPage.ets` | `ui/preview/FileInfoScreen.kt` + `util/FileOpener.kt` + FileProvider | ✅ 对等 |
| 视频播放（mpv 核心、手势、倍速、音轨/字幕、播放列表菜单、本地字幕、自动连播、IPTV 分组节目单、hideToolbar、遥控器） | `MpvVideoEngine.ets` + `VideoPlayerPage.ets` | `media/MpvEngine.kt` + `ui/video/VideoPlayerScreen.kt` | ✅ 对等（详见 §2） |
| 音频播放（播放列表、封面主色、主界面歌词、信息面板、播放模式、后台） | `AudioPlayerPage.ets` + AVSession | `ui/audio/AudioPlayerScreen.kt` + `playback/AudioSession.kt` + `AudioPlaybackService.kt` | ✅ 对等（详见 §3） |
| 缓存管理 | `RemoteCache.ets` + `CachePage` | `data/cache/RemoteCache.kt` + `ui/settings/CacheScreen.kt`（按来源清理 + 清空全部） | ✅ 对等 |
| 设置页 | `SettingsPage.ets` | `ui/settings/SettingsScreen.kt`（分区对齐、弹层编辑、扫码、缓存摘要） | ✅ 对等 |
| 流媒体页（最近链接、协议 chip、扫码） | `MediaStreamPage.ets` | `ui/stream/MediaStreamScreen.kt` | ✅ 对等 |
| IPTV（m3u/txt 解析、分组、EPG 台标、记录、扫码） | `IptvPage.ets` + `IptvParser` + `EpgRepository` | `ui/iptv/IptvScreen.kt` + `util/IptvParser.kt` + `util/Epg.kt`（模糊匹配；仅解析 `<channel>` 台标） | ✅ 对等 |
| 智慧屏手机扫码填写 | 自研二维码 + TCP HTTP 服务 | zxing 二维码 + NanoHTTPD（同样 8765–8785、一次性 token、GET/POST、403） | ✅ 对等 |
| 大屏/遥控器 | ArkUI 焦点系统 | `ui/Layout.kt` 断点 + `ui/components/Focus.kt` 焦点高亮 + 宽屏 NavigationRail 常驻 + 视频/图片页 DPAD | ✅ 对等（见 §5） |

## 2. 播放器（mpv）相关差异

1. **libmpv 版本**：`dev.jdtech.mpv:libmpv:0.4.1`（Maven Central，AAR 含 libmpv/FFmpeg/libass，minSdk 26，二进制 GPL-3.0-or-later）。
   - 1.1.0 的 AAR 以 compileSdk 36/37 构建并依赖 Kotlin 2.2.10 stdlib，与本工程 AGP 8.7.3 / compileSdk 35 / Kotlin 2.0.21 不兼容，0.4.1 为可用且稳定的版本。
   - 0.4.1 的 `MPVLib` 是**进程级静态单例**（`MPVLib.create(ctx)/init()/destroy()`），同一时刻只有一个 mpv 实例。因此视频页与音频后台共用 `MpvEngine`；进入视频页时会先结束音频播放（HarmonyOS 版为两套独立引擎）。
2. **渲染与解码**：`vo=gpu` + `gpu-context=android` + `opengl-es=yes`，`hwdec=auto-safe`（真机走 MediaCodec 硬解，模拟器/不支持时自动回退软解），`ao=audiotrack,opensles`。视频画面通过 `SurfaceView` 的 `Surface` 绑定给 mpv。
3. **字幕**：内嵌文本字幕、内嵌 PGS 图形字幕、外挂 SRT/ASS/VTT/SUP 均由 mpv/libass 直接渲染，不再移植鸿蒙版的 `SubtitleManager` / `SupSubtitle` 叠层解析。外挂字幕从同目录匹配同名字幕文件，经本机 `MediaStreamServer` 以 URL 交给 `sub-add`；字幕菜单另提供“选择本地字幕…”（系统文件选择器，复制到 `cacheDir` 后 `sub-add`）。容器加载后按鸿蒙 `pickDefaultSubtitle` 策略默认选择：第一个外挂文本字幕 → 第一个内嵌文本轨 → 关闭。
4. **M2TS/TS 时长**：优先使用 mpv 的 duration；仅当 duration 缺失时用移植的 `MpegTsDuration`（PCR 首尾差值，只读头尾）回退驱动进度条与 seek。
5. **远程/本机播放**：统一经本机回环 HTTP 代理 `MediaStreamServer`（NanoHTTPD，127.0.0.1 随机端口，20 字符 token，Range/206/416，单次响应上限 64MB）交给 mpv；本机 SAF 文件也走代理（`LocalFs.readRange` 使用 `ParcelFileDescriptor` + `FileChannel` 随机读），避免 content:// 兼容问题。
6. **自动横屏**：进入视频页（含流媒体/IPTV，对齐鸿蒙 `enterLandscape`）即设置 `SCREEN_ORIENTATION_SENSOR_LANDSCAPE`，退出恢复 `UNSPECIFIED`；仅大屏设备（≥840dp 或电视）不强制旋转。使用 `SENSOR_LANDSCAPE` 而非 `LANDSCAPE`，可无视手机系统旋转锁。
7. **播放列表与 IPTV 节目单**：底栏“列表”按钮弹出同目录视频（名称升序、当前项高亮）；IPTV 模式隐藏顶栏（返回入口在节目单内），左侧分类 + 右侧频道两层节目单，遥控器上/下选台、左/右切列、确认换台，换台即写 IPTV 播放记录（`key=iptv|url`、`hideToolbar=true`）。`hideToolbar` 为 true 时隐藏底栏。
8. **亮度与常亮**：上下滑手势调窗口亮度，退出页面恢复进入前亮度；`FLAG_KEEP_SCREEN_ON` 仅在播放/缓冲时保持，暂停/出错恢复系统息屏。

## 3. 音频与后台播放

- 音频与视频共用 mpv 实例；`MpvEngine.ensureCreated(context, audioOnly=true)` 时设置 `vo=null`、`hwdec=no`，不绑定 Surface。
- 元数据（标题/艺术家/专辑/专辑艺术家/作曲/流派/年份/封面）通过 `MediaMetadataRetriever` 读取；远程音频优先用 `RepositoryMediaDataSource`（基于 `FileRepository.readRange` 的随机读 `MediaDataSource`）只读标签所需片段，避免为了元数据整文件下载，失败再回退 `RemoteCache` 物化。
- 在线歌词：LRCLIB 优先（同步歌词），失败回退网易云；LRC 解析与高亮逻辑逐行移植自 `LyricsRepository.ets`。歌词在主界面封面与进度条之间内联滚动高亮；头部“信息”按钮弹出音频信息面板（标题/艺术家/专辑/专辑艺术家/作曲/流派/年份/备注/时长/大小/格式/路径）。
- 封面主色：从封面位图提取饱和平均色，用于播放按钮、进度条与歌词高亮（对齐鸿蒙 `updateAccentColor`）。
- 播放模式：列表循环 / 单曲循环 / 随机播放；随机使用 Fisher-Yates 洗牌队列（`util/ShuffleQueue.kt`，不含当前曲、手动切歌后跳过当前曲），界面“下一首”、通知栏/锁屏 `onNext` 都走 `AudioSession.next()` 遵循模式，单曲循环自然结束用 `seekTo(0)+play()` 重播。
- 后台播放：`AudioSession` 单例持有播放队列/当前曲目/元数据/歌词并驱动 mpv；`AudioPlaybackService`（前台服务 `mediaPlayback` + `MediaSessionCompat` + MediaStyle 通知，上一首/播放暂停/下一首）通过 `AudioPlaybackController` 回调 `AudioSession`。
  - 离开音频页后音频继续播放，通知栏/锁屏/耳机按键可控制上一首/下一首/暂停；自动连播、单曲循环、随机播放由 `AudioSession` 内置的 mpv 状态收集器驱动，不依赖页面存活。
  - 再次进入同一首时直接附着到当前会话；进入视频页会先调用 `AudioSession.stop()` 停止音频并释放 mpv（共用实例）。
- Android 13+ 的 `POST_NOTIFICATIONS` 在 `MainActivity.onCreate` 中请求；拒绝后音频仍可播放，只是不显示通知。

## 4. 安全实现差异

| 项 | HarmonyOS 版 | Android 版 |
|---|---|---|
| 密码存储 | Asset Store Kit（HUKS 托管） | Android Keystore AES-256-GCM + SharedPreferences 存密文（`SecretStore.kt`） |
| 路径穿越 | `PathGuard.ets` | `util/PathGuard.kt`（同规则移植） |
| 日志脱敏 | `Logger.redact` | `Logger.redact`（password/token/Authorization/Basic 凭据/URL userinfo） |
| 图片作者链接 | EXIF 作者→版权→描述中提取 URL，不限 scheme，系统打开 | 同逻辑（`SafeLink.firstUrlAnyScheme`，作者→版权→描述→备注）；右下角按钮与信息弹层改为“复制链接到剪贴板”（对齐鸿蒙 `copyLink`） |
| WebView 文档预览 | 仅 rawfile + 虚拟同源地址 + 关闭 JSBridge | 仅从 `file:///android_asset/viewer/...` 加载页面与离线脚本（allowFileAccess=true，fileAccessFromFileURLs=false）；`shouldInterceptRequest` 只放行 `https://tomato.doc.local/{doc,worker}`，其余网络请求 403；无 JSBridge，禁用 onlineImageAccess / mixedContent |
| TLS | 系统默认校验证书 | OkHttp 默认校验 / commons-net FTPS 默认校验（`network_security_config.xml` 仅允许明文，不关闭证书校验） |

## 5. 待真机验证 / 已知限制

0. **离线 pdf.js 版本**：HarmonyOS 版内置 pdf.js 3.11，使用了较新的 JS 语法（`??=`/类静态块），在 API 30 模拟器的旧版 WebView（Chromium 83）上报 `SyntaxError` 无法加载；Android 版改为 **pdf.js 2.16.105 legacy 构建**（API 与 `getDocument` 用法兼容，页面渲染已验证）。Android 9 真机若系统 WebView 未更新到较新版本，同样依赖该 legacy 构建。
1. **SAF 目录树在本模拟器（API 30，320×640）上无法通过 DocumentsUI 进入子目录**（系统选择器自身问题），未能完成"选目录 → 浏览 → 本机播放"的端到端冒烟；已用 `file://` 来源（应用私有目录）验证浏览/预览/mpv 播放，建议在真机/更大的模拟器上复测 SAF。
2. **mpv 在 x86_64 模拟器**：已在 API 30 x86_64 模拟器验证 `gpu-context=android` + 软件解码可渲染画面（SMPTE 彩条）并输出音频；4K/硬解表现以真机为准。
3. **`MPV_FORMAT_NONE` 属性订阅**：`track-list` 订阅用于触发轨道刷新，若 0.4.1 JNI 不回调 `MPV_FORMAT_NONE`，则在 `FILE_LOADED` 后已主动调用 `refreshTracks()`，功能不受影响。
4. **键盘/遥控器**：`LocalTvFocus`（`ui/components/Focus.kt`）统一判定 TV 设备（`uiMode=television`）、强制大屏布局或键盘输入模式；`focusRing` 为所有可交互控件（按钮/图标按钮/Chip/菜单项/列表行/卡片/开关/滑块/导航栏项/视频控制栏/节目单）提供 3dp 焦点边框 + 轻微放大。各页面根容器使用 `tvFocusGuard`（`pageRoot`）保证进入页面、数据加载完成、弹层关闭、视频返回后焦点自动落到首个可用控件，永不丢失。视频页由根节点唯一持有焦点：方向键/确认键统一处理（画面：确认播放暂停、左右 seek/换台、上下唤出控制栏/节目单；控制栏：左右在按钮间移动、确认执行、上键回画面；IPTV 节目单：上下选台并自动滚动到选中项、左右切列、确认换台、支持频道键）；控制栏仅在焦点停在画面且无菜单打开时自动隐藏。图片查看器根节点持有焦点（左右切图、确认缩放、上键顶部按钮、下键链接按钮）；文本预览支持上下键滚动；设置页整行开关与左右键调滑块；音频页默认聚焦播放按钮。手机触屏交互不变。
5. **音频歌词**：主界面内联滚动歌词并随播放高亮（对齐鸿蒙）；音频信息面板通过头部“信息”按钮弹出。
6. **扫描填写（PairingServer）** 的 HTML 表单与鸿蒙版对齐，但 Android 13+ 在部分设备上后台 Wi-Fi 获取局域网 IP 可能返回空，`LanAddress.firstIpv4` 回退 `127.0.0.1`（仅本机可达）。
7. **EPG 台标**：`EpgRepository` 只解析 `<channel>` 台标（含名称模糊包含匹配与结果缓存），**不解析** `<programme>` 节目单（对齐鸿蒙版，界面仅使用台标；EPG 可达 7MB / 数万条节目单，逐条解析在 Android 上非常慢且无人使用）。读取按 8MB 限长流式读入、用 `indexOf` 线性定位 `<channel>` 块并限制 2 万频道，最近一次成功结果按 URL 缓存在内存；EPG 在后台异步加载，不阻塞频道列表显示。设置里的 `epgUrl` 优先于 m3u 头部 `x-tvg-url`（对齐鸿蒙）。
   - **IPTV 大播放列表**：解析/分组全部在 `Dispatchers.Default`/`IO` 线程；`IptvParser` 预编译正则、`lineSequence` 逐行解析、按（分组+URL）去重并限制 10 万频道；频道落盘改为 `filesDir/iptv/playlist.json`（`JsonReader`/`JsonWriter` 流式读写 + 临时文件原子替换，不再塞进 SharedPreferences），`IptvStore` 以 `StateFlow<IptvState>` 懒加载（`ensureLoaded()` 在 IO/Default 线程，Application 启动不解析）；进入 IPTV 页优先展示缓存，只有地址变化或手动刷新才联网；刷新时保留旧列表并显示进度条，同一时间只保留一个刷新/EPG 任务。旧版 `tomato_iptv` 的 `channels_json` 在首次加载时自动迁移并清理。
8. **`FtpFs` 显式 FTPS**：端口 21 时按 AUTH TLS 处理；部分服务器要求 `execPBSZ/execPROT` 顺序或证书配置，需真机验证。
9. **SMB / FTP 真实服务器未在本机验证**：已通过 smbj / commons-net 编译与接口适配，但模拟器冒烟只覆盖了本机目录与 WebDAV（见下）。
10. **文档预览渲染尺寸**：DOCX/PPTX 在窄屏上按固定纸张宽度渲染，需要双指缩放查看；与鸿蒙版 `maximum-scale=6` 一致。
11. **本轮对齐尚未运行期复测**：本轮完成了代码与单元测试层面的查漏补缺（断点布局、缩略图/图片缓存与 EXIF 方向、视频播放列表/本地字幕/默认字幕/IPTV 节目单、音频信息面板/内联歌词/随机队列/流式元数据、文档外部打开与错误重试、IPTV/流媒体/设置/缓存、扫码表单解码修复）；本机 `adb devices` 为空（无已启动的模拟器/真机），运行期冒烟待补。
12. **`MediaMetadataRetriever` 的流式元数据**：远程音频元数据优先经 `RepositoryMediaDataSource` 读取；个别设备/编码下 `setDataSource(MediaDataSource)` 可能读不到封面或标签，此时自动回退 `RemoteCache` 物化再读（与旧行为一致）。

### 已在 API 30 x86_64 模拟器上完成的冒烟

- 安装启动、首页空态 / 来源卡片 / 继续播放卡片；
- 添加/保存 WebDAV 来源（表单校验、保存、返回首页刷新）；
- 本机 `file://` 来源浏览、目录列表、图片缩略图；
- 文本预览（UTF-8 编码探测）、图片查看器（显示 / 信息 / 链接按钮）、PDF / DOCX / XLSX / PPTX 离线渲染；
- mpv 播放本地 MKV / MP4（画面 + 音频，自动横屏，控制栏、进度、自动连播、播放历史写入）；
- WebDAV 列表、远程图片缩略图（RemoteCache）与远程视频经本机回环代理播放（HTTP Range）；
- 流媒体页 URL 播放（mpv loadfile 本机代理 URL）；
- IPTV：设置里的 m3u 地址拉取、分组、频道列表、播放、D-Pad 左右换台；
- 音频：播放、进度、切歌按钮、后台继续播放 + 通知 + MediaSession；
- 大屏布局下的「手机扫码填写」：二维码、GET 表单 200、POST 提交回显、关闭后服务停止；
- 设置页与缓存管理（统计、清理全部）。

## 6. 有意保留的 Android 差异

以下 Android 能力多于或不同于 HarmonyOS，但属于有意保留（已确认以 HarmonyOS 为准的前提下，仅保留更合理或平台必需的部分）：

1. 浏览页显示全部文件类型（HarmonyOS 仅显示目录 + 音频/视频/图片），否则文本/PDF/Office 预览不可达。
2. 支持添加“本机目录”来源（SAF 目录树）；HarmonyOS 只有“播放本机文件”单文件入口。
3. 文件信息页额外显示修改时间与 MIME。
4. 音频/视频共用单个 mpv 实例（libmpv 0.4.1 进程级静态单例限制）。
5. 图片查看器链接字段提取覆盖 作者/版权/描述/备注 四字段（HarmonyOS 实际只用作者/版权）。
6. IPTV 页保留右上角刷新与扫码按钮（HarmonyOS 仅在设置页提供扫码）。
7. Material 3 组件与 HarmonyOS Design 的视觉差异（菜单替代左滑、ExtendedFAB 等）。
8. 存储来源支持配置自定义 HTTP Header（多行 `名称: 值`），保存在来源配置中；WebDAV 来源的列目录、缩略图、Range 播放、测试连接以及历史记录重播都会携带（其余来源类型不产生 HTTP 请求，不生效）。

## 7. 与计划稿的差异

- minSdk 取 **28**（Android 9），不是计划稿笔误的 26。
- `FileSystemClient` 无 `openStream`（无调用方）；`PlayableMedia(url, mimeType, size)`。
- `FileEntryFactory` 为顶层 `object`。
- 设置项里的"添加按钮左右切换"没有接入智慧感知（Android 无对应传感器 API），只保留 `addButtonLeft` 设置与宽屏时的左右 FAB 位置。