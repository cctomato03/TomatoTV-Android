package com.cctomato.tv.ui.audio

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.media.MpvEngine
import com.cctomato.tv.model.AudioPlayMode
import com.cctomato.tv.model.FileEntryFactory
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.model.FileSorter
import com.cctomato.tv.model.PlaybackSpeeds
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.playback.AudioSession
import com.cctomato.tv.ui.MediaParams
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.ui.components.tvRowFocus
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.LyricsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 音频播放页（mpv 音频 + 播放列表 + 封面 + 在线歌词 + 后台播放）。
 * 播放状态由 AudioSession 单例持有：离开页面后音频继续在后台播放，通知栏/锁屏可控制；
 * 再次进入同一首时直接附着到当前会话，不重新起播。
 * 对齐鸿蒙 AudioPlayerPage：主界面内联滚动歌词、音频信息弹层、封面主色。
 */
@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun AudioPlayerScreen(
    params: MediaParams,
    onBack: () -> Unit
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvMode = com.cctomato.tv.ui.components.LocalTvFocus.current
    val mpv by MpvEngine.state.collectAsState()
    val ui by AudioSession.ui.collectAsState()
    val settings = container.settings()
    val playRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val speedButtonRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    var playMode by remember { mutableStateOf(settings.playMode) }
    var sheet by remember { mutableStateOf("") }
    var speedMenu by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(-1f) }
    var lyricIndex by remember { mutableIntStateOf(-1) }
    var accentColor by remember { mutableStateOf(Color(0xFFE54835)) }
    val lyricListState = rememberLazyListState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val durationMs = mpv.durationMs
    val positionMs = if (dragPosition >= 0f) (dragPosition * durationMs).toLong() else mpv.positionMs

    LaunchedEffect(params.sourceId, params.path) {
        val current = AudioSession.ui.value
        val sameTrack = current.sourceId == params.sourceId && current.currentPath == params.path &&
            current.playlist.isNotEmpty() && MpvEngine.isCreated()
        if (sameTrack) {
            AudioSession.ensureCollector()
            return@LaunchedEffect
        }
        // 准备新的播放队列：当前目录全部音频
        val src = container.findSource(params.sourceId)
        val list: List<com.cctomato.tv.model.FileEntry>
        if (src != null) {
            list = try {
                val parent = params.path.substringBeforeLast('/', "/").ifEmpty { "/" }
                val siblings = withContext(Dispatchers.IO) { container.repository.list(src, parent) }
                val audios = FileSorter.sort(siblings, container.settings().sortMode)
                    .filter { !it.isDirectory && it.kind == PreviewKind.AUDIO }
                if (audios.isNotEmpty()) audios else listOf(
                    FileEntryFactory.file(params.name, params.path, params.size, 0, FileKinds.mimeOfKind(PreviewKind.AUDIO, params.name))
                )
            } catch (e: Exception) {
                listOf(FileEntryFactory.file(params.name, params.path, params.size, 0, FileKinds.mimeOfKind(PreviewKind.AUDIO, params.name)))
            }
        } else {
            list = listOf(FileEntryFactory.file(params.name, params.path, params.size, 0, FileKinds.mimeOfKind(PreviewKind.AUDIO, params.name)))
        }
        if (!MpvEngine.isCreated()) MpvEngine.ensureCreated(context, audioOnly = true)
        val idx = list.indexOfFirst { it.path == params.path }.coerceAtLeast(0)
        AudioSession.start(context, params.sourceId, list, idx)
    }

    // 歌词高亮
    LaunchedEffect(mpv.positionMs, ui.lyricLines) {
        if (ui.lyricLines.isNotEmpty()) {
            val idx = LyricsRepository.indexAt(ui.lyricLines, mpv.positionMs)
            if (idx != lyricIndex) {
                lyricIndex = idx
                if (idx >= 0) {
                    try {
                        lyricListState.animateScrollToItem((idx - 2).coerceAtLeast(0))
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    // 封面主色（对齐鸿蒙 updateAccentColor）：提取饱和平均色用于播放按钮/进度条/歌词高亮
    LaunchedEffect(ui.cover) {
        val art = ui.cover
        if (art != null) {
            accentColor = withContext(Dispatchers.Default) { accentColorOf(art) }
        } else {
            accentColor = Color(0xFFE54835)
        }
    }

    fun cyclePlayMode() {
        playMode = AudioPlayMode.next(playMode)
        container.settingsStore.setPlayMode(playMode)
    }

    val playlist = ui.playlist
    val playlistIndex = ui.index

    Box(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            overlayOpen = sheet.isNotEmpty() || speedMenu,
            contentKey = listOf(ui.currentPath, sheet, speedMenu),
            requesters = arrayOf(playRequester)
        ).background(MaterialTheme.colorScheme.surface)
    ) {
        // 封面模糊背景
        val art: Bitmap? = ui.cover
        if (art != null) {
            Image(
                bitmap = art.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(60.dp)
            )
            Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color(0xEE000000)))))
        }

        Column(modifier = Modifier.fillMaxSize()) {
            PageHeader(title = "正在播放", subtitle = playlist.getOrNull(playlistIndex)?.name ?: "", onBack = onBack) {
                Box {
                    IconButton(
                        onClick = { speedMenu = true },
                        modifier = Modifier.focusRequester(speedButtonRequester).focusRing(CircleShape, tvMode, MaterialTheme.colorScheme.primary)
                    ) { Icon(Icons.Default.Speed, contentDescription = "倍速") }
                    DropdownMenu(
                        expanded = speedMenu,
                        onDismissRequest = {
                            speedMenu = false
                            if (tvMode) runCatching { speedButtonRequester.requestFocus() }
                        }
                    ) {
                        PlaybackSpeeds.LIST.forEach { sp ->
                            com.cctomato.tv.ui.components.TvDropdownMenuItem(
                                text = { Text(PlaybackSpeeds.label(sp), color = if (sp == mpv.speed) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                                onClick = {
                                    speedMenu = false
                                    AudioSession.setSpeed(sp)
                                    if (tvMode) runCatching { speedButtonRequester.requestFocus() }
                                }
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { sheet = "info" },
                    modifier = Modifier.focusRing(CircleShape, tvMode, MaterialTheme.colorScheme.primary)
                ) { Icon(Icons.Default.Info, contentDescription = "音频信息") }
            }

            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(0.52f).aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (art != null) {
                        Image(
                            bitmap = art.asImageBitmap(), contentDescription = "封面", contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(96.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(ui.title.ifEmpty { "未在播放" }, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                val sub = listOf(ui.artist, ui.album).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "未知艺术家" }
                Text(sub, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)

                // 主界面滚动歌词（对齐鸿蒙 AudioPlayerPage.lyricsView）
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    when {
                        ui.lyricsLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("歌词加载中…", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ui.lyricLines.isNotEmpty() -> LazyColumn(state = lyricListState, modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(ui.lyricLines) { i, line ->
                                Text(
                                    line.text,
                                    fontSize = if (i == lyricIndex) 17.sp else 15.sp,
                                    fontWeight = if (i == lyricIndex) FontWeight.Medium else FontWeight.Normal,
                                    color = if (i == lyricIndex) accentColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                                )
                            }
                        }
                        ui.lyricsRaw != null -> SelectionContainerBox {
                            Text(
                                LyricsRepository.plainText(ui.lyricsRaw ?: ""),
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            )
                        }
                        else -> Text(ui.error ?: "暂无歌词", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(Fmt.duration(positionMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    com.cctomato.tv.ui.components.TvSlider(
                        value = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                        onValueChange = { dragPosition = it },
                        onValueChangeFinished = {
                            if (dragPosition >= 0f && durationMs > 0) AudioSession.seekTo((dragPosition * durationMs).toLong())
                            dragPosition = -1f
                        },
                        enabled = durationMs > 0,
                        step = 0.02f,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(Fmt.duration(durationMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { AudioSession.previous() },
                        modifier = Modifier.focusRing(CircleShape, tvMode, accentColor)
                    ) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "上一首", modifier = Modifier.size(36.dp))
                    }
                    IconButton(
                        onClick = { AudioSession.toggle() },
                        modifier = Modifier
                            .size(72.dp)
                            .background(accentColor, RoundedCornerShape(50))
                            .focusRequester(playRequester)
                            .focusRing(CircleShape, tvMode, MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(
                            if (mpv.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (mpv.playing) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    IconButton(
                        onClick = { AudioSession.next() },
                        modifier = Modifier.focusRing(CircleShape, tvMode, accentColor)
                    ) {
                        Icon(Icons.Default.SkipNext, contentDescription = "下一首", modifier = Modifier.size(36.dp))
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { cyclePlayMode() },
                        modifier = Modifier.focusRing(CircleShape, tvMode, MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(
                            when (playMode) {
                                AudioPlayMode.SINGLE -> Icons.Default.RepeatOne
                                AudioPlayMode.SHUFFLE -> Icons.Default.Shuffle
                                else -> Icons.Default.Repeat
                            },
                            contentDescription = AudioPlayMode.label(playMode)
                        )
                    }
                    IconButton(
                        onClick = { sheet = "playlist" },
                        modifier = Modifier.focusRing(CircleShape, tvMode, MaterialTheme.colorScheme.primary)
                    ) { Icon(Icons.Default.QueueMusic, contentDescription = "播放列表") }
                }
                Text(AudioPlayMode.label(playMode), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (sheet == "playlist") {
        ModalBottomSheet(onDismissRequest = { sheet = "" }, sheetState = sheetState) {
            val firstItemRequester = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(playlist.size) {
                if (tvMode && playlist.isNotEmpty()) {
                    withFrameNanos { }
                    runCatching { firstItemRequester.requestFocus() }
                }
            }
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("播放列表（${playlist.size}）", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    com.cctomato.tv.ui.components.TvTextButton(onClick = { sheet = "" }) { Text("关闭") }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.height(420.dp)) {
                    itemsIndexed(playlist) { i, item ->
                        val shape = RoundedCornerShape(10.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .then(if (i == 0) Modifier.focusRequester(firstItemRequester) else Modifier)
                                .tvRowFocus(shape)
                                .clickable {
                                    sheet = ""
                                    scope.launch { AudioSession.playIndex(i) }
                                }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.MusicNote, contentDescription = null, tint = if (i == playlistIndex) accentColor else MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, color = if (i == playlistIndex) accentColor else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Fmt.size(item.size), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    if (sheet == "info") {
        ModalBottomSheet(onDismissRequest = { sheet = "" }, sheetState = sheetState) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("音频信息", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    com.cctomato.tv.ui.components.TvTextButton(onClick = { sheet = "" }) { Text("关闭") }
                }
                Spacer(Modifier.height(8.dp))
                Column(modifier = Modifier.height(440.dp).verticalScroll(rememberScrollState())) {
                    InfoRow("标题", ui.title.ifEmpty { params.name })
                    InfoRow("艺术家", ui.artist.ifEmpty { "未知" })
                    InfoRow("专辑", ui.album.ifEmpty { "未知" })
                    if (ui.albumArtist.isNotEmpty()) InfoRow("专辑艺术家", ui.albumArtist)
                    if (ui.composer.isNotEmpty()) InfoRow("作曲", ui.composer)
                    if (ui.genre.isNotEmpty()) InfoRow("流派", ui.genre)
                    if (ui.date.isNotEmpty()) InfoRow("年份", ui.date)
                    if (ui.comment.isNotEmpty()) InfoRow("备注", ui.comment)
                    InfoRow("时长", Fmt.duration(durationMs))
                    InfoRow("大小", Fmt.size(playlist.getOrNull(playlistIndex)?.size ?: params.size))
                    InfoRow("格式", params.name.substringAfterLast('.', "").uppercase().ifEmpty { "未知" })
                    InfoRow("路径", ui.currentPath.ifEmpty { params.path })
                }
            }
        }
    }
}

/** 选择容器：信息/歌词纯文本可复制 */
@Composable
private fun SelectionContainerBox(content: @Composable () -> Unit) {
    androidx.compose.foundation.text.selection.SelectionContainer {
        content()
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 2.dp))
    }
    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/** 从封面位图提取饱和主色（对齐鸿蒙 updateAccentColor 的平均+饱和处理） */
private fun accentColorOf(bitmap: Bitmap): Color {
    return try {
        val sample = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        var rSum = 0.0
        var gSum = 0.0
        var bSum = 0.0
        var count = 0
        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val c = sample.getPixel(x, y)
                val r = android.graphics.Color.red(c)
                val g = android.graphics.Color.green(c)
                val b = android.graphics.Color.blue(c)
                val max = maxOf(r, g, b)
                val min = minOf(r, g, b)
                // 忽略过暗/过灰/过亮的像素
                if (max > 40 && max - min > 30 && max < 245) {
                    rSum += r; gSum += g; bSum += b; count++
                }
            }
        }
        if (count == 0) return Color(0xFFE54835)
        val r = (rSum / count).toInt().coerceIn(0, 255)
        val g = (gSum / count).toInt().coerceIn(0, 255)
        val b = (bSum / count).toInt().coerceIn(0, 255)
        // 适度提亮，保证在浅色背景上可见
        Color(
            (r + (255 - r) * 0.12).toInt(),
            (g + (255 - g) * 0.12).toInt(),
            (b + (255 - b) * 0.12).toInt()
        )
    } catch (e: Exception) {
        Color(0xFFE54835)
    }
}
