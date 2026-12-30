package com.cctomato.tv.ui.image

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.media.MediaMetadata
import com.cctomato.tv.model.FileEntryFactory
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.model.FileSorter
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.ImageDecoder
import com.cctomato.tv.util.ImageMemoryCache
import com.cctomato.tv.util.SafeLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class ImageInfoState(
    val width: Int = 0,
    val height: Int = 0,
    val format: String = "",
    val takenAt: String = "",
    val artist: String = "",
    val copyright: String = "",
    val description: String = "",
    val comment: String = ""
)

private const val DECODE_MAX_EDGE = 2400

/**
 * 图片查看器（对齐鸿蒙 ImageViewerPage）：
 * 全屏黑底、HorizontalPager 左右切换、双击缩放 + 双指缩放 1×–5× + 平移、
 * 缩放>1 时禁用翻页、信息面板（尺寸/格式/大小/拍摄时间/作者/版权/描述/链接）、
 * 右下角常显「链接」按钮（复制作者链接到剪贴板）。
 * 像素走 ImageMemoryCache（LRU 6 张）并预取相邻图，切图不重复解码/请求。
 */
@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun ImageViewerScreen(
    sourceId: String,
    initialPath: String,
    name: String,
    size: Long,
    onBack: () -> Unit
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvMode = com.cctomato.tv.ui.components.LocalTvFocus.current
    val source = remember(sourceId) { container.findSource(sourceId) }
    val rootRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val backRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val linkRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var paths by remember { mutableStateOf(listOf(initialPath)) }
    var names by remember { mutableStateOf(mapOf(initialPath to name)) }
    var sizes by remember { mutableStateOf(mapOf(initialPath to size)) }
    var index by remember { mutableStateOf(0) }
    var showInfo by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(ImageInfoState()) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }

    // 同目录图片按当前排序方式组成轮播（与浏览页一致）
    LaunchedEffect(sourceId, initialPath) {
        try {
            val src = source ?: return@LaunchedEffect
            val parent = initialPath.substringBeforeLast('/', "/").ifEmpty { "/" }
            val all = withContext(Dispatchers.IO) { container.repository.list(src, parent) }
            val images = FileSorter.sort(all, container.settings().sortMode).filter { !it.isDirectory && it.kind == PreviewKind.IMAGE }
            if (images.isNotEmpty()) {
                paths = images.map { it.path }
                names = images.associate { it.path to it.name }
                sizes = images.associate { it.path to it.size }
                index = paths.indexOf(initialPath).coerceAtLeast(0)
            }
        } catch (_: Exception) {
        }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { paths.size })
    LaunchedEffect(index, paths.size) {
        if (paths.isNotEmpty() && pagerState.currentPage != index) pagerState.scrollToPage(index)
    }
    // 左右滑动时同步当前索引
    LaunchedEffect(pagerState.currentPage) {
        if (paths.isNotEmpty() && pagerState.currentPage != index) index = pagerState.currentPage
    }

    val currentPath = paths.getOrNull(index) ?: initialPath
    val currentName = names[currentPath] ?: name
    val currentSize = sizes[currentPath] ?: size

    // 加载当前图：命中内存缓存直接显示，否则物化后采样解码（EXIF 方向校正）
    LaunchedEffect(currentPath, sourceId) {
        zoom = 1f
        offset = Offset.Zero
        info = ImageInfoState()
        val cached = ImageMemoryCache.peek(sourceId, currentPath)
        if (cached != null) {
            bitmap = cached
            loading = false
        } else {
            loading = true
            try {
                val src = source
                if (src != null) {
                    val decoded = withContext(Dispatchers.IO) {
                        ImageMemoryCache.ensure(sourceId, currentPath) {
                            val entry = FileEntryFactory.file(currentName, currentPath, currentSize, 0, FileKinds.mimeOfKind(PreviewKind.IMAGE, currentName))
                            val local = container.repository.materializeToPath(src, entry)
                            ImageDecoder.decode(local, DECODE_MAX_EDGE)
                        }
                    }
                    bitmap = decoded
                }
            } catch (_: Exception) {
            } finally {
                loading = false
            }
        }
        // 元数据（尺寸/格式/拍摄时间/作者/版权/描述/链接）
        try {
            val src = source
            if (src != null) {
                val entry = FileEntryFactory.file(currentName, currentPath, currentSize, 0, FileKinds.mimeOfKind(PreviewKind.IMAGE, currentName))
                val local = withContext(Dispatchers.IO) { container.repository.materializeToPath(src, entry) }
                val meta = withContext(Dispatchers.IO) { MediaMetadata.readImage(local) }
                info = ImageInfoState(
                    meta.width, meta.height, meta.format.ifEmpty { currentName.substringAfterLast('.', "").uppercase() },
                    meta.takenAt, meta.artist, meta.copyright, meta.description, meta.comment
                )
            }
        } catch (_: Exception) {
        }
    }

    // 预取左右相邻图
    LaunchedEffect(paths, index, sourceId) {
        val src = source ?: return@LaunchedEffect
        for (delta in 1..1) {
            for (target in listOf(index - delta, index + delta)) {
                if (target < 0 || target >= paths.size) continue
                val path = paths[target]
                if (ImageMemoryCache.peek(sourceId, path) != null) continue
                val targetName = names[path] ?: path.substringAfterLast('/')
                val targetSize = sizes[path] ?: 0L
                withContext(Dispatchers.IO) {
                    ImageMemoryCache.ensure(sourceId, path) {
                        val entry = FileEntryFactory.file(targetName, path, targetSize, 0, FileKinds.mimeOfKind(PreviewKind.IMAGE, targetName))
                        val local = container.repository.materializeToPath(src, entry)
                        ImageDecoder.decode(local, DECODE_MAX_EDGE)
                    }
                }
            }
        }
    }

    fun linkTarget(): String {
        val i = info
        // 作者 → 版权 → 描述/备注 中提取 URL（对齐鸿蒙 ImageViewerPage，不限 scheme）
        for (text in listOf(i.artist, i.copyright, i.description, i.comment)) {
            val url = SafeLink.firstUrlAnyScheme(text)
            if (url.isNotEmpty()) return url
        }
        return ""
    }

    fun copyLink() {
        val target = linkTarget()
        if (target.isEmpty()) {
            Toast.makeText(context, "这张图片没有作者链接", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("link", target))
        Toast.makeText(context, "链接已复制", Toast.LENGTH_SHORT).show()
    }

    androidx.activity.compose.BackHandler { onBack() }
    LaunchedEffect(Unit) {
        if (tvMode) runCatching { rootRequester.requestFocus() }
    }
    // 信息弹层关闭后把焦点还给根节点，避免遥控器失去焦点
    LaunchedEffect(showInfo) {
        if (!showInfo && tvMode) runCatching { rootRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootRequester)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        if (index > 0) index -= 1
                        true
                    }
                    Key.DirectionRight -> {
                        if (index < paths.size - 1) index += 1
                        true
                    }
                    Key.DirectionUp -> {
                        runCatching { backRequester.requestFocus() }
                        true
                    }
                    Key.DirectionDown -> {
                        runCatching { linkRequester.requestFocus() }
                        true
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (zoom > 1.01f) {
                            zoom = 1f
                            offset = Offset.Zero
                        } else {
                            zoom = 2.5f
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable()
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = zoom <= 1.01f,
            modifier = Modifier.fillMaxSize(),
            key = { paths[it] }
        ) { page ->
            val pagePath = paths.getOrNull(page) ?: return@HorizontalPager
            val isCurrent = page == pagerState.currentPage
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (isCurrent && loading) {
                    CircularProgressIndicator(color = Color.White)
                } else if (isCurrent && bitmap != null) {
                    val bmp = bitmap
                    if (bmp != null) {
                        val scale = if (isCurrent) zoom else 1f
                        val off = if (isCurrent) offset else Offset.Zero
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = currentName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = off.x
                                    translationY = off.y
                                }
                                .pointerInput(Unit) {
                                    detectTapGestures(onDoubleTap = {
                                        if (isCurrent) {
                                            if (zoom > 1.01f) {
                                                zoom = 1f
                                                offset = Offset.Zero
                                            } else {
                                                zoom = 2.5f
                                            }
                                        }
                                    })
                                }
                                .pointerInput(isCurrent) {
                                    // 自定义缩放/平移手势：
                                    // - 单指且未放大时不消费事件，交给 HorizontalPager 左右切换；
                                    // - 双指（缩放）或已放大（平移）时才消费事件。
                                    if (!isCurrent) return@pointerInput
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        do {
                                            val event = awaitPointerEvent()
                                            val pressedCount = event.changes.count { it.pressed }
                                            val zoomChange = event.calculateZoom()
                                            val panChange = event.calculatePan()
                                            if (pressedCount > 1 || zoom > 1.01f) {
                                                val nextZoom = (zoom * zoomChange).coerceIn(1f, 5f)
                                                zoom = nextZoom
                                                offset = if (nextZoom > 1.01f) {
                                                    Offset(offset.x + panChange.x, offset.y + panChange.y)
                                                } else {
                                                    Offset.Zero
                                                }
                                                event.changes.forEach { it.consume() }
                                            }
                                        } while (event.changes.any { it.pressed })
                                    }
                                }
                        )
                    } else {
                        Text("无法解码该图片", color = Color.White)
                    }
                } else if (isCurrent) {
                    Text("无法解码该图片", color = Color.White)
                }
            }
        }

        // 顶栏
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp).align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .background(Color(0x66000000), CircleShape)
                    .focusRequester(backRequester)
                    .focusRing(CircleShape, tvMode, Color.White)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Spacer(Modifier.width(8.dp))
            Text(currentName, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (paths.size > 1) {
                Text("${index + 1} / ${paths.size}", color = Color.White, fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
            }
            IconButton(
                onClick = { showInfo = true },
                modifier = Modifier
                    .background(Color(0x66000000), CircleShape)
                    .focusRing(CircleShape, tvMode, Color.White)
            ) {
                Icon(Icons.Default.Info, contentDescription = "图片信息", tint = Color.White)
            }
        }

        // 右下角常显「链接」按钮：复制作者链接到剪贴板（对齐鸿蒙 ImageViewerPage.copyLink）
        IconButton(
            onClick = { copyLink() },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .size(52.dp)
                .background(Color(0x88000000), CircleShape)
                .focusRequester(linkRequester)
                .focusRing(CircleShape, tvMode, Color.White)
        ) {
            Icon(Icons.Default.Link, contentDescription = "复制图片链接", tint = Color.White)
        }
    }

    if (showInfo) {
        ModalBottomSheet(onDismissRequest = { showInfo = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
                Text(currentName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Spacer(Modifier.height(8.dp))
                MetaRow("尺寸", if (info.width > 0) "${info.width} × ${info.height}" else "--")
                MetaRow("格式", info.format.ifEmpty { "--" })
                MetaRow("大小", Fmt.size(currentSize))
                if (info.takenAt.isNotEmpty()) MetaRow("拍摄时间", info.takenAt)
                if (info.artist.isNotEmpty()) MetaRow("作者", info.artist)
                if (info.copyright.isNotEmpty()) MetaRow("版权", info.copyright)
                if (info.description.isNotEmpty()) MetaRow("描述", info.description)
                val target = linkTarget()
                if (target.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("链接", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.width(80.dp))
                        Text(
                            target,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    com.cctomato.tv.ui.components.TvButton(
                        onClick = { copyLink() },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("复制链接") }
                }
            }
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.width(80.dp))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
