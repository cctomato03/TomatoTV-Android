# 第三方组件与许可

番茄TV Android 版包含以下第三方组件。应用整体按 **GPL-3.0-or-later** 发布，原因是播放核心 libmpv 的二进制为 GPL-3.0-or-later。

| 组件 | 版本 | 用途 | 许可 |
|---|---|---|---|
| libmpv-android（`dev.jdtech.mpv:libmpv`） | 0.4.1 | mpv 播放核心（libmpv + FFmpeg + libass 等） | 源码 MIT；AAR 二进制 **GPL-3.0-or-later** |
| mpv | 0.42.0 | 播放器内核 | GPL-2.0-or-later |
| FFmpeg | 9.0.2 | 解封装/解码 | GPL-3.0-or-later |
| libass | 0.17.5 | 字幕渲染 | ISC |
| libplacebo | 7.387.0 | 渲染 | LGPL-2.1-or-later |
| dav1d | 1.5.4 | AV1 解码 | BSD-2-Clause |
| AndroidX / Jetpack Compose / Material 3 | BOM 2024.10.01 | UI | Apache-2.0 |
| Kotlin / kotlinx.coroutines | 2.0.21 / 1.8.1 | 语言与协程 | Apache-2.0 |
| OkHttp | 4.12.0 | HTTP | Apache-2.0 |
| Gson | 2.11.0 | JSON | Apache-2.0 |
| Coil | 2.7.0 | 图片加载 | Apache-2.0 |
| SMBJ | 0.13.0 | SMB2/3 客户端 | Apache-2.0 |
| Apache Commons Net | 3.11.1 | FTP / FTPS | Apache-2.0 |
| NanoHTTPD | 2.3.1 | 本机 HTTP 服务 / 扫码表单 | BSD-3-Clause |
| ZXing Core | 3.5.3 | 二维码生成 | Apache-2.0 |
| AndroidX Media | 1.0.0 | MediaSession 后台播放 | Apache-2.0 |
| pdf.js | 3.11 | PDF 离线预览 | Apache-2.0 |
| docx-preview | 0.3.x | DOCX 离线预览 | Apache-2.0 |
| JSZip | 3.x | DOCX 解压 | MIT |
| SheetJS (xlsx) | 0.18.x | XLSX 离线预览 | Apache-2.0 |
| pptx-preview | 1.0.7 | PPTX 离线预览 | MIT |
| ExifInterface | 1.3.7 | 图片 EXIF | Apache-2.0 |

## GPL 合规说明

- 本应用通过 Maven Central 使用未修改的 libmpv-android AAR；其源码与构建脚本见 <https://github.com/jarnedemeulemeester/libmpv-android>。
- 应用源码（本仓库）以 GPL-3.0-or-later 提供；分发二进制时需同时提供对应源码与构建方式。
- 关于页「开源许可」中已向用户展示上述组件与许可。
