package com.cctomato.tv.ui.video

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.media.MpvEngine
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileEntryFactory
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.model.FileSorter
import com.cctomato.tv.model.IptvChannel
import com.cctomato.tv.model.PlayHistoryRecord
import com.cctomato.tv.model.PlayHistoryScope
import com.cctomato.tv.model.PlaybackSpeeds
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.model.SubtitleIds
import com.cctomato.tv.model.SubtitleKind
import com.cctomato.tv.model.SubtitleOrigin
import com.cctomato.tv.model.TrackOption
import com.cctomato.tv.ui.MediaParams
import com.cctomato.tv.ui.components.LocalTvFocus
import com.cctomato.tv.ui.components.TvDropdownMenuItem
import com.cctomato.tv.util.ByteReader
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.MpegTsDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 视频页遥控器焦点区域：播放器画面 / 控制栏 / IPTV 节目单 / 错误态按钮 */
private enum class PlayerFocusArea { PLAYER, CONTROLS, GUIDE, ERROR }

/** 控制栏可聚焦动作（按遥控器左右键在列表内移动） */
private data class PlayerAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val onSelect: () -> Unit
)

/** 手动焦点环（视频页由根节点统一持有焦点，子控件按索引绘制高亮） */
private fun Modifier.manualFocus(active: Boolean, shape: androidx.compose.ui.graphics.Shape = CircleShape): Modifier =
    if (active) this.border(3.dp, Color.White, shape) else this

/**
 * 视频播放页（mpv 核心，对齐鸿蒙 VideoPlayerPage 的交互与功能）：
 * - 播放列表菜单（同目录视频、当前项高亮、点击切集）
 * - 手势 seek / 左右半屏调亮度、音量
 * - 倍速 / 音轨 / 字幕（内嵌 + 外挂 + 选择本地字幕）/ 默认字幕策略
 * - IPTV 模式：分类 + 频道两层节目单，遥控器上/下选台、左/右切列、确认换台
 * - hideToolbar（IPTV 隐藏底栏与顶栏，返回入口在节目单内）
 *
 * 遥控器（TV）焦点策略：
 * 页面根 Box 是唯一的焦点目标，永远持有焦点（不会因为控制栏自动隐藏、切菜单、返回后而丢失）。
 * 方向键/确认键由根节点统一处理，焦点区域与选中项通过 [PlayerFocusArea] / [controlIndex] 记录，
 * 并在对应按钮上绘制高亮边框——不依赖 Compose 几何焦点搜索（根节点铺满全屏时几何搜索无法进入内部按钮）。
 */
@Composable
fun VideoPlayerScreen(
    params: MediaParams,
    onBack: () -> Unit
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val state by MpvEngine.state.collectAsState()
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val tvMode = LocalTvFocus.current

    var title by remember { mutableStateOf(params.name) }
    var sourceName by remember { mutableStateOf("") }
    var streamUrl by remember { mutableStateOf(params.streamUrl) }
    var currentEntry by remember {
        mutableStateOf(
            FileEntryFactory.file(params.name, params.path, params.size, 0, FileKinds.mimeOfKind(params.kind, params.name))
        )
    }
    var playlist by remember { mutableStateOf(listOf<FileEntry>()) }
    var playlistIndex by remember { mutableStateOf(0) }
    var pcrDuration by remember { mutableLongStateOf(0) }
    var externalSubs by remember { mutableStateOf(listOf<Pair<String, String>>()) } // (url, label)
    var controlsVisible by remember { mutableStateOf(true) }
    var dragPosition by remember { mutableFloatStateOf(-1f) }
    var speedMenu by remember { mutableStateOf(false) }
    var audioMenu by remember { mutableStateOf(false) }
    var subMenu by remember { mutableStateOf(false) }
    var playlistMenu by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var preparing by remember { mutableStateOf(true) }
    var surfaceAttached by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var gestureHint by remember { mutableStateOf("") }
    var subtitleTouched by remember { mutableStateOf(false) }

    // IPTV 节目单（分类 + 频道）：数据来自 IptvStore（后台加载/分组），不再在主线程解析
    val iptvState by container.iptvStore.state.collectAsState()
    val iptvGroups = iptvState.groups
    var iptvGroupIndex by remember { mutableIntStateOf(0) }
    var iptvChannelIndex by remember { mutableIntStateOf(0) }
    var iptvFocusArea by remember { mutableStateOf("channel") }
    var iptvCurrentUrl by remember { mutableStateOf("") }
    val groupListState = rememberLazyListState()
    val channelListState = rememberLazyListState()

    // 遥控器焦点状态
    var focusArea by remember { mutableStateOf(PlayerFocusArea.PLAYER) }
    var controlIndex by remember { mutableIntStateOf(0) }
    var errorFocusIndex by remember { mutableIntStateOf(0) }
    val rootFocusRequester = remember { FocusRequester() }

    val safeGroupIndex = iptvGroupIndex.coerceIn(0, (iptvGroups.size - 1).coerceAtLeast(0))
    val currentIptvChannels: List<IptvChannel> = iptvGroups.getOrNull(safeGroupIndex)?.second ?: emptyList()
    val safeChannelIndex = iptvChannelIndex.coerceIn(0, (currentIptvChannels.size - 1).coerceAtLeast(0))

    val durationMs = if (state.durationMs > 0) state.durationMs else pcrDuration
    val positionMs = if (dragPosition >= 0f) (dragPosition * durationMs).toLong() else state.positionMs
    val iptvPanelShown = params.iptv && controlsVisible && iptvGroups.isNotEmpty()
    val anyMenuOpen = speedMenu || audioMenu || subMenu || playlistMenu
    val errorShown = errorText != null && !state.loaded

    // 进入页面：沉浸、横屏（手机）
    var brightnessChanged by remember { mutableStateOf(false) }
    var originalBrightness by remember { mutableFloatStateOf(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window?.setDecorFitsSystemWindows(false)
            window?.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
        } else {
            @Suppress("DEPRECATION")
            window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        // 自动横屏（对齐鸿蒙 enterLandscape）：除智慧屏/2in1 外，进入视频页一律横屏——
        // 包含流媒体与 IPTV（此前错误地排除了 streamUrl/iptv，导致这两类视频不旋转）。
        // 用 SENSOR_LANDSCAPE 而非 LANDSCAPE：手机常锁定竖屏，SENSOR_LANDSCAPE 可无视系统旋转锁。
        val configuration = context.resources.configuration
        val isTv = (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
        val isLargeScreen = configuration.smallestScreenWidthDp >= 840
        if (!isTv && !isLargeScreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        originalBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        onDispose {
            try {
                MpvEngine.unbindSurface()
                MpvEngine.stop()
                MpvEngine.release()
            } catch (_: Exception) {
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // 恢复进入页面前的窗口亮度（对齐鸿蒙 restoreBrightness）
            if (brightnessChanged) {
                try {
                    val attrs = window?.attributes
                    if (attrs != null) {
                        attrs.screenBrightness = originalBrightness
                        window.attributes = attrs
                    }
                } catch (_: Exception) {
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window?.setDecorFitsSystemWindows(true)
                window?.insetsController?.show(android.view.WindowInsets.Type.systemBars())
            } else {
                @Suppress("DEPRECATION")
                window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    // 常亮：仅播放/缓冲时保持亮屏（暂停/出错恢复系统息屏，对齐鸿蒙）
    LaunchedEffect(state.playing, state.buffering) {
        val window = activity?.window
        if (state.playing || state.buffering) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // 解析可播放 URL 并打开
    suspend fun openEntry(entry: FileEntry, startMs: Long = 0) {
        preparing = true
        errorText = null
        pcrDuration = 0
        subtitleTouched = false
        try {
            val src = container.findSource(params.sourceId)
            val url: String
            val size: Long
            if (params.streamUrl.isNotEmpty()) {
                url = params.streamUrl
                size = 0
            } else if (src == null) {
                throw IllegalStateException("来源不存在")
            } else {
                val media = withContext(Dispatchers.IO) { container.repository.playable(src, entry) }
                url = media.url
                size = media.size
                // 远程 M2TS/TS 时长探测回退（mpv 通常能给出时长，仅在其缺失时探测）
                if (entry.name.lowercase().let { it.endsWith(".ts") || it.endsWith(".m2ts") || it.endsWith(".mts") } && size > 0) {
                    scope.launch {
                        val probe = MpegTsDuration.probe(object : ByteReader {
                            override fun size(): Long = size
                            override suspend fun read(position: Long, length: Int): ByteArray =
                                container.repository.readRange(src, entry.path, position, length)
                        })
                        if (probe > 0) pcrDuration = probe
                    }
                }
            }
            // 外挂字幕：同目录 SRT/ASS/VTT/SUP
            externalSubs = emptyList()
            val src2 = container.findSource(params.sourceId)
            if (src2 != null) {
                try {
                    val parent = entry.path.substringBeforeLast('/', "/").ifEmpty { "/" }
                    val siblings = withContext(Dispatchers.IO) { container.repository.list(src2, parent) }
                    val base = entry.name.substringBeforeLast('.')
                    val subs = siblings.filter {
                        !it.isDirectory && (it.name.substringAfterLast('.', "").lowercase() in listOf("srt", "ass", "ssa", "vtt", "sup")) &&
                            (it.name.substringBeforeLast('.').equals(base, true) || it.name.substringBeforeLast('.').startsWith(base, true))
                    }
                    val list = ArrayList<Pair<String, String>>()
                    for (sub in subs) {
                        try {
                            val subMedia = withContext(Dispatchers.IO) { container.repository.playable(src2, sub) }
                            list.add(subMedia.url to sub.name)
                        } catch (_: Exception) {
                        }
                    }
                    externalSubs = list
                } catch (_: Exception) {
                }
            }
            currentEntry = entry
            title = entry.name
            MpvEngine.open(url, startMs)
            started = true
        } catch (e: Exception) {
            errorText = e.message?.takeIf { it.isNotBlank() } ?: "无法播放该媒体"
            preparing = false
        }
    }

    /** IPTV 首次定位当前频道并起播（只执行一次：iptvCurrentUrl 为空时） */
    fun openIptvInitial() {
        if (!params.iptv || iptvCurrentUrl.isNotEmpty()) return
        val groups = iptvGroups
        if (groups.isEmpty()) return
        val channels = iptvState.channels
        val current = channels.firstOrNull { it.url == params.streamUrl } ?: channels.firstOrNull() ?: return
        val g = groups.indexOfFirst { group -> group.second.any { it.url == current.url } }.coerceAtLeast(0)
        iptvGroupIndex = g
        iptvChannelIndex = groups[g].second.indexOfFirst { it.url == current.url }.coerceAtLeast(0)
        iptvCurrentUrl = current.url
        streamUrl = current.url
        title = current.name
        MpvEngine.open(current.url)
        started = true
    }

    // 首次进入：加载播放列表并打开
    LaunchedEffect(params.sourceId, params.path, params.streamUrl, params.iptv) {
        // 视频与音频共用 mpv 实例：进入视频页先停止音频后台播放并释放引擎
        com.cctomato.tv.playback.AudioSession.stop(context)
        MpvEngine.ensureCreated(context, audioOnly = false)
        if (params.iptv) {
            // IPTV 模式：频道/分组来自 IptvStore（磁盘缓存懒加载 + 后台解析），打开动作在下方状态就绪后执行
            container.iptvStore.ensureLoaded()
            if (iptvGroups.isNotEmpty()) {
                openIptvInitial()
            }
        } else if (params.streamUrl.isNotEmpty()) {
            title = params.name.ifEmpty { "流媒体" }
            MpvEngine.open(params.streamUrl)
            started = true
        } else {
            val src = container.findSource(params.sourceId)
            sourceName = src?.name ?: ""
            try {
                val entry = currentEntry
                if (src != null) {
                    val parent = params.path.substringBeforeLast('/', "/").ifEmpty { "/" }
                    val siblings = withContext(Dispatchers.IO) { container.repository.list(src, parent) }
                    // 同目录视频按名称升序组成播放列表（对齐鸿蒙 loadVideoPlaylist）
                    val videos = FileSorter.sort(siblings, com.cctomato.tv.model.SortMode.NAME_ASC)
                        .filter { !it.isDirectory && it.kind == PreviewKind.VIDEO }
                    playlist = videos
                    playlistIndex = videos.indexOfFirst { it.path == params.path }.coerceAtLeast(0)
                }
                openEntry(entry)
            } catch (e: Exception) {
                errorText = e.message?.takeIf { it.isNotBlank() } ?: "无法打开该媒体"
                preparing = false
            }
        }
    }

    /** IPTV 首次定位当前频道并起播（只执行一次：iptvCurrentUrl 为空时） */
    // IptvStore 缓存/分组就绪后补做首次起播（进入页面时可能还在读磁盘）
    LaunchedEffect(params.iptv, iptvState.loaded, iptvState.groups) {
        if (params.iptv && iptvCurrentUrl.isEmpty() && iptvGroups.isNotEmpty()) {
            openIptvInitial()
        }
    }

    // 状态同步
    LaunchedEffect(state.loaded, state.error, currentEntry.path) {
        if (state.loaded) {
            preparing = false
            if (!params.pickedLocal && params.streamUrl.isEmpty() && !params.iptv && params.sourceId.isNotEmpty()) {
                container.playHistoryStore.add(
                    PlayHistoryScope.STORAGE,
                    PlayHistoryRecord(
                        key = "${params.sourceId}|${currentEntry.path}",
                        title = currentEntry.name,
                        path = currentEntry.path,
                        sourceId = params.sourceId,
                        playedAt = System.currentTimeMillis()
                    ),
                    container.settings().storageHistoryLimit
                )
            }
        }
        if (state.error != null) {
            errorText = state.error
            preparing = false
        }
    }

    // 外挂字幕添加到 mpv（容器加载完成后）
    LaunchedEffect(state.loaded, externalSubs) {
        if (state.loaded && externalSubs.isNotEmpty()) {
            for ((url, label) in externalSubs) {
                MpvEngine.addExternalSubtitle(url, label)
            }
        }
    }

    // 默认字幕策略（对齐鸿蒙 pickDefaultSubtitle）：
    // 用户未手动选择时——优先第一个外挂文本字幕，否则第一个内嵌文本轨，否则关闭
    LaunchedEffect(state.loaded, state.subtitleTracks, externalSubs) {
        if (!state.loaded || subtitleTouched) return@LaunchedEffect
        val externalText = state.subtitleTracks.firstOrNull {
            it.origin == SubtitleOrigin.EXTERNAL && it.kind == SubtitleKind.TEXT
        }
        val embeddedText = state.subtitleTracks.firstOrNull {
            it.origin == SubtitleOrigin.EMBEDDED && it.kind == SubtitleKind.TEXT
        }
        val pick = externalText ?: embeddedText
        if (pick != null && state.selectedSubtitleId != pick.id) {
            subtitleTouched = true
            MpvEngine.selectSubtitle(pick.id)
        }
    }

    // 结束自动连播
    LaunchedEffect(state.ended) {
        if (state.ended && !params.iptv && params.streamUrl.isEmpty() && container.settings().videoAutoPlayNext && playlist.size > 1) {
            val next = (playlistIndex + 1) % playlist.size
            playlistIndex = next
            openEntry(playlist[next])
        }
    }

    // 控制栏 4 秒淡出：只在焦点停在播放器画面且没有菜单打开时隐藏；
    // 用户正在控制栏/节目单内操作时保持显示，避免“焦点所在按钮被移除”导致焦点丢失。
    LaunchedEffect(controlsVisible, state.playing, focusArea, anyMenuOpen) {
        if (controlsVisible && state.playing && focusArea == PlayerFocusArea.PLAYER && !anyMenuOpen) {
            delay(4000)
            if (focusArea == PlayerFocusArea.PLAYER && !anyMenuOpen) {
                controlsVisible = false
            }
        }
    }

    // 控制栏隐藏时焦点回到播放器画面
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) focusArea = PlayerFocusArea.PLAYER
    }

    // 错误态出现时把焦点切到错误按钮
    LaunchedEffect(errorShown) {
        if (errorShown) {
            focusArea = PlayerFocusArea.ERROR
            errorFocusIndex = 0
        } else if (focusArea == PlayerFocusArea.ERROR) {
            focusArea = PlayerFocusArea.PLAYER
        }
    }

    // 任何菜单关闭后把焦点还给根节点（Popup 关闭后窗口焦点可能短暂丢失）
    LaunchedEffect(speedMenu, audioMenu, subMenu, playlistMenu) {
        if (!anyMenuOpen && tvMode) {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    // IPTV 节目单：选中分类/频道始终滚动到可视区域，遥控器上下移动时用户能看到当前项
    LaunchedEffect(safeGroupIndex, iptvGroups.size) {
        if (iptvGroups.isNotEmpty()) runCatching { groupListState.animateScrollToItem(safeGroupIndex) }
    }
    LaunchedEffect(safeChannelIndex, safeGroupIndex, currentIptvChannels.size) {
        if (currentIptvChannels.isNotEmpty()) runCatching { channelListState.animateScrollToItem(safeChannelIndex) }
    }

    // 本地字幕选择
    val localSubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val name = runCatching {
                        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                        }
                    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "subtitle"
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext !in listOf("srt", "vtt", "ass", "ssa", "sup")) {
                        Toast.makeText(context, "不支持的字幕格式", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    val target = File(context.cacheDir, "subtitle_local_${System.currentTimeMillis()}.$ext")
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            target.outputStream().use { out -> input.copyTo(out) }
                        } ?: throw IllegalStateException("无法读取字幕文件")
                    }
                    val sid = MpvEngine.addExternalSubtitle(target.absolutePath, name)
                    if (sid >= 0) {
                        subtitleTouched = true
                        MpvEngine.selectSubtitle(sid)
                    } else {
                        Toast.makeText(context, "字幕加载失败", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, "字幕加载失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun togglePlay() {
        MpvEngine.togglePause()
        controlsVisible = true
    }

    fun playIptvChannel(channel: IptvChannel) {
        if (channel.url == iptvCurrentUrl) return
        iptvCurrentUrl = channel.url
        streamUrl = channel.url
        title = channel.name
        preparing = true
        errorText = null
        subtitleTouched = false
        // IPTV 播放记录（对齐鸿蒙 recordIptvHistory：key=iptv|url、hideToolbar=true）
        val limit = container.settings().iptvHistoryLimit
        if (limit > 0) {
            container.playHistoryStore.add(
                PlayHistoryScope.IPTV,
                PlayHistoryRecord(
                    key = "iptv|${channel.url}", title = channel.name, path = channel.url,
                    sourceId = "", streamUrl = channel.url, hideToolbar = true,
                    playedAt = System.currentTimeMillis()
                ),
                limit
            )
        }
        MpvEngine.open(channel.url)
    }

    fun switchIptv(delta: Int) {
        if (iptvGroups.isEmpty()) return
        val channels = currentIptvChannels
        if (channels.isEmpty()) return
        val next = ((safeChannelIndex + delta) % channels.size + channels.size) % channels.size
        iptvChannelIndex = next
        playIptvChannel(channels[next])
    }

    fun moveIptvSelection(delta: Int) {
        if (iptvFocusArea == "group") {
            if (iptvGroups.isEmpty()) return
            val next = ((safeGroupIndex + delta) % iptvGroups.size + iptvGroups.size) % iptvGroups.size
            iptvGroupIndex = next
            iptvChannelIndex = 0
        } else {
            val channels = currentIptvChannels
            if (channels.isEmpty()) return
            val next = ((safeChannelIndex + delta) % channels.size + channels.size) % channels.size
            iptvChannelIndex = next
        }
    }

    fun confirmIptvSelection() {
        if (iptvFocusArea == "group") {
            iptvChannelIndex = 0
            iptvFocusArea = "channel"
            return
        }
        val channel = currentIptvChannels.getOrNull(safeChannelIndex) ?: return
        playIptvChannel(channel)
    }

    /** 控制栏动作列表：按遥控器左右键依次移动，确认键执行当前动作 */
    val actions: List<PlayerAction> = buildList {
        if (!params.iptv) {
            add(PlayerAction("back", "返回", Icons.AutoMirrored.Filled.ArrowBack) { onBack() })
        }
        if (params.iptv && currentIptvChannels.isNotEmpty()) {
            add(PlayerAction("prev", "上一台", Icons.Default.Replay10) { switchIptv(-1); controlsVisible = true })
        } else {
            add(PlayerAction("rew", "快退 10 秒", Icons.Default.Replay10) { MpvEngine.seekBy(-10_000); controlsVisible = true })
        }
        add(PlayerAction("play", if (state.playing) "暂停" else "播放", if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow) { togglePlay() })
        if (params.iptv && currentIptvChannels.isNotEmpty()) {
            add(PlayerAction("next", "下一台", Icons.Default.Forward10) { switchIptv(1); controlsVisible = true })
        } else {
            add(PlayerAction("ff", "快进 10 秒", Icons.Default.Forward10) { MpvEngine.seekBy(10_000); controlsVisible = true })
        }
        add(PlayerAction("speed", "倍速", Icons.Default.Speed) { speedMenu = true })
        add(PlayerAction("audio", "音轨", Icons.Default.Audiotrack, enabled = state.audioTracks.isNotEmpty()) { audioMenu = true })
        add(PlayerAction("sub", "字幕", Icons.Default.Subtitles) { subMenu = true })
        if (!params.iptv && params.streamUrl.isEmpty() && playlist.isNotEmpty()) {
            add(PlayerAction("playlist", "播放列表", Icons.Default.PlaylistPlay) { playlistMenu = true })
        }
    }
    fun actionFocused(id: String): Boolean =
        tvMode && focusArea == PlayerFocusArea.CONTROLS && actions.getOrNull(controlIndex)?.id == id

    fun enterControls() {
        if (actions.isEmpty()) return
        controlsVisible = true
        focusArea = PlayerFocusArea.CONTROLS
        // 从画面进入控制栏时默认落在播放/暂停按钮上（最常用）
        controlIndex = actions.indexOfFirst { it.id == "play" }.coerceAtLeast(0)
    }

    fun handleBack() {
        when {
            anyMenuOpen -> {
                speedMenu = false; audioMenu = false; subMenu = false; playlistMenu = false
            }
            iptvPanelShown && focusArea == PlayerFocusArea.GUIDE -> {
                focusArea = PlayerFocusArea.PLAYER
                controlsVisible = false
            }
            else -> onBack()
        }
    }

    /** 遥控器按键统一入口（根节点持有焦点） */
    fun handleKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        // 菜单展开时由 Popup 处理按键
        if (anyMenuOpen) return false
        val key = event.key
        if (key == Key.Back || key == Key.Escape) {
            handleBack()
            return true
        }
        if (errorShown) {
            when (key) {
                Key.DirectionLeft, Key.DirectionRight -> {
                    errorFocusIndex = 1 - errorFocusIndex
                    return true
                }
                Key.DirectionUp, Key.DirectionDown -> return true
                Key.DirectionCenter, Key.Enter -> {
                    if (errorFocusIndex == 0) {
                        errorText = null
                        scope.launch { openEntry(currentEntry) }
                    } else {
                        onBack()
                    }
                    return true
                }
                else -> return false
            }
        }
        when (focusArea) {
            PlayerFocusArea.CONTROLS -> {
                when (key) {
                    Key.DirectionLeft -> {
                        controlIndex = if (actions.isEmpty()) 0 else ((controlIndex - 1) % actions.size + actions.size) % actions.size
                        return true
                    }
                    Key.DirectionRight -> {
                        controlIndex = if (actions.isEmpty()) 0 else (controlIndex + 1) % actions.size
                        return true
                    }
                    Key.DirectionUp -> {
                        focusArea = PlayerFocusArea.PLAYER
                        return true
                    }
                    Key.DirectionDown -> return true
                    Key.DirectionCenter, Key.Enter, Key.Spacebar, Key.MediaPlayPause -> {
                        val action = actions.getOrNull(controlIndex)
                        if (action != null && action.enabled) action.onSelect()
                        return true
                    }
                    Key.ChannelUp -> { if (params.iptv) switchIptv(-1); return true }
                    Key.ChannelDown -> { if (params.iptv) switchIptv(1); return true }
                    else -> return false
                }
            }
            PlayerFocusArea.GUIDE -> {
                when (key) {
                    Key.DirectionUp -> { moveIptvSelection(-1); controlsVisible = true; return true }
                    Key.DirectionDown -> { moveIptvSelection(1); controlsVisible = true; return true }
                    Key.DirectionLeft -> { iptvFocusArea = "group"; return true }
                    Key.DirectionRight -> { iptvFocusArea = "channel"; return true }
                    Key.DirectionCenter, Key.Enter -> { confirmIptvSelection(); return true }
                    Key.ChannelUp -> { switchIptv(-1); return true }
                    Key.ChannelDown -> { switchIptv(1); return true }
                    else -> return false
                }
            }
            PlayerFocusArea.PLAYER -> {
                when (key) {
                    Key.DirectionCenter, Key.Enter, Key.Spacebar, Key.MediaPlayPause -> {
                        togglePlay()
                        return true
                    }
                    Key.DirectionLeft -> {
                        if (params.iptv) switchIptv(-1) else MpvEngine.seekBy(-10_000)
                        controlsVisible = true
                        return true
                    }
                    Key.DirectionRight -> {
                        if (params.iptv) switchIptv(1) else MpvEngine.seekBy(10_000)
                        controlsVisible = true
                        return true
                    }
                    Key.DirectionUp -> {
                        controlsVisible = true
                        if (params.iptv && iptvGroups.isNotEmpty()) {
                            focusArea = PlayerFocusArea.GUIDE
                            iptvFocusArea = "channel"
                        }
                        return true
                    }
                    Key.DirectionDown -> {
                        if (!controlsVisible) {
                            controlsVisible = true
                            return true
                        }
                        if (params.iptv && iptvGroups.isNotEmpty()) {
                            // IPTV：下键进入节目单选台；再按上键返回画面
                            focusArea = PlayerFocusArea.GUIDE
                            iptvFocusArea = "channel"
                        } else {
                            enterControls()
                        }
                        return true
                    }
                    Key.ChannelUp -> { if (params.iptv) switchIptv(-1); return true }
                    Key.ChannelDown -> { if (params.iptv) switchIptv(1); return true }
                    else -> return false
                }
            }
            else -> return false
        }
    }

    BackHandler {
        handleBack()
    }

    // 进入页面/错误态变化时确保根节点持有焦点（视频页焦点永不丢失的关键）
    LaunchedEffect(Unit) {
        runCatching { rootFocusRequester.requestFocus() }
    }
    LaunchedEffect(errorShown) {
        if (tvMode) runCatching { rootFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            // onKeyEvent 必须在 focusable 之前（作为焦点节点的父节点才能收到按键）
            .onKeyEvent { event -> handleKey(event) }
            .focusable()
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { controlsVisible = true },
                    onDragEnd = {
                        if (dragPosition >= 0f && durationMs > 0) {
                            MpvEngine.seekTo((dragPosition * durationMs).toLong())
                        }
                        dragPosition = -1f
                        gestureHint = ""
                    }
                ) { change, dragAmount ->
                    change.consume()
                    if (durationMs <= 0) return@detectDragGestures
                    if (kotlin.math.abs(dragAmount.x) >= kotlin.math.abs(dragAmount.y)) {
                        val base = if (dragPosition >= 0f) dragPosition else (state.positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                        val next = (base + dragAmount.x / size.width * 0.5f).coerceIn(0f, 1f)
                        dragPosition = next
                        val delta = ((next * durationMs) - state.positionMs).toLong()
                        gestureHint = if (delta >= 0) "快进 ${delta / 1000} 秒" else "快退 ${-delta / 1000} 秒"
                    } else {
                        // 上下滑动：右侧调音量，左侧调亮度
                        val delta = -dragAmount.y / size.height
                        if (change.position.x > size.width / 2) {
                            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val next = (cur + (delta * max).toInt()).coerceIn(0, max)
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                            gestureHint = "音量 ${next * 100 / max}%"
                        } else {
                            val attrs = activity?.window?.attributes
                            if (attrs != null) {
                                val base = if (attrs.screenBrightness < 0f) 0.5f else attrs.screenBrightness
                                val next = (base + delta).coerceIn(0.01f, 1f)
                                attrs.screenBrightness = next
                                activity.window.attributes = attrs
                                brightnessChanged = true
                                gestureHint = "亮度 ${(next * 100).toInt()}%"
                            }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures {
                    controlsVisible = !controlsVisible
                    if (!controlsVisible) focusArea = PlayerFocusArea.PLAYER
                }
            }
    ) {
        // 视频画面
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            MpvEngine.bindSurface(holder.surface)
                            surfaceAttached = true
                            if (!started && params.streamUrl.isNotEmpty()) {
                                MpvEngine.open(params.streamUrl)
                                started = true
                            }
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            if (!surfaceAttached) {
                                MpvEngine.bindSurface(holder.surface)
                                surfaceAttached = true
                            }
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            MpvEngine.unbindSurface()
                            surfaceAttached = false
                        }
                    })
                }
            }
        )

        // 加载/缓冲
        if (preparing || state.buffering) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }

        // 错误态
        val err = errorText
        if (err != null && !state.loaded) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("无法播放", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(err, color = Color(0xFFCCCCCC), fontSize = 14.sp)
                Spacer(Modifier.height(16.dp))
                androidx.compose.material3.Button(
                    onClick = { errorText = null; scope.launch { openEntry(currentEntry) } },
                    modifier = Modifier.manualFocus(tvMode && errorShown && errorFocusIndex == 0, RoundedCornerShape(24.dp))
                ) { Text("重试") }
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.manualFocus(tvMode && errorShown && errorFocusIndex == 1, RoundedCornerShape(24.dp))
                ) { Text("返回", color = Color.White) }
            }
        }

        // 手势提示
        if (gestureHint.isNotEmpty()) {
            Box(modifier = Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
                Text(gestureHint, color = Color.White, fontSize = 18.sp, modifier = Modifier.background(Color(0xAA000000), RoundedCornerShape(12.dp)).padding(horizontal = 20.dp, vertical = 10.dp))
            }
        }

        // 顶部栏 + 底部工具栏
        if (controlsVisible) {
            Column(modifier = Modifier.fillMaxSize()) {
                // IPTV 模式隐藏顶栏（返回入口在节目单内，对齐鸿蒙）
                if (!params.iptv) {
                    Row(
                        modifier = Modifier.fillMaxWidth().background(Color(0x99000000)).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.manualFocus(actionFocused("back"))
                        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White) }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = when {
                                params.iptv -> ""
                                sourceName.isNotEmpty() -> sourceName
                                params.streamUrl.isNotEmpty() -> "流媒体"
                                else -> ""
                            }
                            if (sub.isNotEmpty()) Text(sub, color = Color(0xFFCCCCCC), fontSize = 12.sp)
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                // hideToolbar：IPTV 等场景只保留画面（对齐鸿蒙 param.hideToolbar）
                if (!params.hideToolbar) {
                    Column(modifier = Modifier.fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        // 进度条（触屏拖动；TV 遥控器用左右键快退/快进或控制栏按钮）
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(Fmt.duration(positionMs), color = Color.White, fontSize = 12.sp)
                            Slider(
                                value = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                                onValueChange = { dragPosition = it },
                                onValueChangeFinished = {
                                    if (dragPosition >= 0f && durationMs > 0) MpvEngine.seekTo((dragPosition * durationMs).toLong())
                                    dragPosition = -1f
                                },
                                enabled = durationMs > 0,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                                    .focusProperties { canFocus = false }
                            )
                            Text(Fmt.duration(durationMs), color = Color.White, fontSize = 12.sp)
                        }
                        // 工具栏：快退 / 播放暂停 / 快进 / 倍速 / 音轨 / 字幕 / 列表
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (params.iptv && currentIptvChannels.isNotEmpty()) {
                                IconButton(
                                    onClick = { switchIptv(-1); controlsVisible = true },
                                    modifier = Modifier.manualFocus(actionFocused("prev"))
                                ) { Icon(Icons.Default.Replay10, contentDescription = "上一台", tint = Color.White) }
                            } else {
                                IconButton(
                                    onClick = { MpvEngine.seekBy(-10_000); controlsVisible = true },
                                    modifier = Modifier.manualFocus(actionFocused("rew"))
                                ) {
                                    Icon(Icons.Default.Replay10, contentDescription = "快退 10 秒", tint = Color.White)
                                }
                            }
                            IconButton(
                                onClick = { togglePlay() },
                                modifier = Modifier.manualFocus(actionFocused("play"))
                            ) {
                                Icon(if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = if (state.playing) "暂停" else "播放", tint = Color.White, modifier = Modifier.size(34.dp))
                            }
                            if (params.iptv && currentIptvChannels.isNotEmpty()) {
                                IconButton(
                                    onClick = { switchIptv(1); controlsVisible = true },
                                    modifier = Modifier.manualFocus(actionFocused("next"))
                                ) { Icon(Icons.Default.Forward10, contentDescription = "下一台", tint = Color.White) }
                            } else {
                                IconButton(
                                    onClick = { MpvEngine.seekBy(10_000); controlsVisible = true },
                                    modifier = Modifier.manualFocus(actionFocused("ff"))
                                ) {
                                    Icon(Icons.Default.Forward10, contentDescription = "快进 10 秒", tint = Color.White)
                                }
                            }
                            Box {
                                IconButton(
                                    onClick = { speedMenu = true },
                                    modifier = Modifier.manualFocus(actionFocused("speed"))
                                ) { Icon(Icons.Default.Speed, contentDescription = "倍速", tint = Color.White) }
                                DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                                    PlaybackSpeeds.LIST.forEach { sp ->
                                        TvDropdownMenuItem(
                                            text = { Text(PlaybackSpeeds.label(sp), color = if (sp == state.speed) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                                            onClick = { speedMenu = false; MpvEngine.setSpeed(sp) }
                                        )
                                    }
                                }
                            }
                            Box {
                                IconButton(
                                    onClick = { audioMenu = true },
                                    enabled = state.audioTracks.isNotEmpty(),
                                    modifier = Modifier.manualFocus(actionFocused("audio"))
                                ) {
                                    Icon(Icons.Default.Audiotrack, contentDescription = "音轨", tint = if (state.audioTracks.isNotEmpty()) Color.White else Color(0x66FFFFFF))
                                }
                                DropdownMenu(expanded = audioMenu, onDismissRequest = { audioMenu = false }) {
                                    state.audioTracks.forEach { track: TrackOption ->
                                        TvDropdownMenuItem(
                                            text = { Text(track.label, color = if (track.index == state.selectedAudioId) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                                            onClick = { audioMenu = false; MpvEngine.selectAudio(track.index) }
                                        )
                                    }
                                }
                            }
                            Box {
                                IconButton(
                                    onClick = { subMenu = true },
                                    modifier = Modifier.manualFocus(actionFocused("sub"))
                                ) {
                                    Icon(Icons.Default.Subtitles, contentDescription = "字幕", tint = Color.White)
                                }
                                DropdownMenu(expanded = subMenu, onDismissRequest = { subMenu = false }) {
                                    TvDropdownMenuItem(
                                        text = { Text("关闭字幕", color = if (state.selectedSubtitleId == SubtitleIds.OFF) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                                        onClick = { subMenu = false; subtitleTouched = true; MpvEngine.selectSubtitle(SubtitleIds.OFF) }
                                    )
                                    state.subtitleTracks.forEach { track ->
                                        TvDropdownMenuItem(
                                            text = { Text(track.label, color = if (track.id == state.selectedSubtitleId) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                                            onClick = { subMenu = false; subtitleTouched = true; MpvEngine.selectSubtitle(track.id) }
                                        )
                                    }
                                    TvDropdownMenuItem(
                                        text = { Text("选择本地字幕…") },
                                        onClick = { subMenu = false; localSubPicker.launch(arrayOf("*/*")) }
                                    )
                                }
                            }
                            // 播放列表菜单（仅存储库视频）
                            if (!params.iptv && params.streamUrl.isEmpty() && playlist.isNotEmpty()) {
                                Box {
                                    IconButton(
                                        onClick = { playlistMenu = true },
                                        modifier = Modifier.manualFocus(actionFocused("playlist"))
                                    ) {
                                        Icon(Icons.Default.PlaylistPlay, contentDescription = "播放列表 ${playlistIndex + 1}/${playlist.size}", tint = Color.White)
                                    }
                                    DropdownMenu(expanded = playlistMenu, onDismissRequest = { playlistMenu = false }) {
                                        playlist.forEachIndexed { i, entry ->
                                            TvDropdownMenuItem(
                                                text = {
                                                    Text(
                                                        entry.name,
                                                        color = if (i == playlistIndex) MaterialTheme.colorScheme.primary else Color.Unspecified,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                },
                                                onClick = {
                                                    playlistMenu = false
                                                    if (i != playlistIndex) {
                                                        playlistIndex = i
                                                        scope.launch { openEntry(entry) }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // IPTV 模式：左侧分类 + 右侧频道节目单（对齐鸿蒙 iptvGuidePanel）
        if (iptvPanelShown) {
            val guideFocused = focusArea == PlayerFocusArea.GUIDE
            val groupColumnFocused = guideFocused && iptvFocusArea == "group"
            val channelColumnFocused = guideFocused && iptvFocusArea == "channel"
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(320.dp)
                    .fillMaxHeight(0.76f)
                    .padding(start = 8.dp)
                    .background(Color(0xAA000000), RoundedCornerShape(16.dp))
                    .then(if (guideFocused) Modifier.border(2.dp, Color(0xFFE54835), RoundedCornerShape(16.dp)) else Modifier)
            ) {
                // 左列：分类
                Column(modifier = Modifier.width(120.dp).fillMaxHeight().padding(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                        }
                        Text("分类", color = if (groupColumnFocused) Color.White else Color(0x99FFFFFF), fontSize = 11.sp)
                    }
                    LazyColumn(state = groupListState) {
                        itemsIndexed(iptvGroups) { i, group ->
                            val selected = i == safeGroupIndex
                            Text(
                                group.first,
                                color = if (selected) Color.White else Color(0xE6FFFFFF),
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .background(
                                        if (selected) Color(0x33E54835) else Color.Transparent,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .then(
                                        if (groupColumnFocused && selected) {
                                            Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                                        } else Modifier
                                    )
                                    .clickable {
                                        iptvGroupIndex = i
                                        iptvChannelIndex = 0
                                        iptvFocusArea = "channel"
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
                // 右列：频道
                Column(modifier = Modifier.weight(1f).fillMaxHeight().padding(6.dp)) {
                    Text(
                        iptvGroups.getOrNull(safeGroupIndex)?.first ?: "",
                        color = if (channelColumnFocused) Color.White else Color(0xCCFFFFFF),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                    )
                    LazyColumn(state = channelListState) {
                        itemsIndexed(currentIptvChannels) { i, channel ->
                            val selected = i == safeChannelIndex
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                                    .background(
                                        if (selected) Color(0x40E54835) else Color.Transparent,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .then(
                                        if (channelColumnFocused && selected) {
                                            Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                                        } else Modifier
                                    )
                                    .clickable {
                                        iptvChannelIndex = i
                                        iptvFocusArea = "channel"
                                        playIptvChannel(channel)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    channel.name,
                                    color = if (selected) Color.White else Color(0xE6FFFFFF),
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (channel.url == iptvCurrentUrl) {
                                    Text("正在播放", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
