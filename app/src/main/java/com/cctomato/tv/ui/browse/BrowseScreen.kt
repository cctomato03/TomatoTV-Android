package com.cctomato.tv.ui.browse

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.data.fs.FsError
import com.cctomato.tv.data.fs.FsErrorKind
import com.cctomato.tv.data.fs.FsErrorText
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.model.FileSorter
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.model.SortMode
import com.cctomato.tv.model.ViewMode
import com.cctomato.tv.ui.Breakpoint
import com.cctomato.tv.ui.DocParams
import com.cctomato.tv.ui.Layout
import com.cctomato.tv.ui.MediaParams
import com.cctomato.tv.ui.components.EmptyState
import com.cctomato.tv.ui.components.LoadingState
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.RoundIconButton
import com.cctomato.tv.ui.components.TvButton
import com.cctomato.tv.ui.components.TvDropdownMenuItem
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.ui.components.tvRowFocus
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.PathGuard
import com.cctomato.tv.util.ThumbnailService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.widget.Toast

private data class Snapshot(
    val path: String,
    val entries: List<FileEntry>,
    val scrollIndex: Int,
    val scrollOffset: Int
)

/** 浏览页（对齐鸿蒙 BrowsePage：面包屑、视图切换、排序、刷新、四态、目录历史、缩略图） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    sourceId: String,
    initialPath: String,
    onBack: () -> Unit,
    onOpenVideo: (MediaParams) -> Unit,
    onOpenAudio: (MediaParams) -> Unit,
    onOpenImage: (DocParams) -> Unit,
    onOpenText: (DocParams) -> Unit,
    onOpenDoc: (DocParams) -> Unit,
    onOpenInfo: (DocParams) -> Unit,
    onEditSource: (String) -> Unit,
    breakpoint: Breakpoint,
    tvMode: Boolean
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val source: FileSource? = remember(sourceId) { container.findSource(sourceId) }
    val settings = container.settings()

    // 路径用 rememberSaveable：进入图片/视频等预览页再返回时恢复到原来的目录，而不是重置为根目录
    var path by rememberSaveable(sourceId) { mutableStateOf(PathGuard.normalize(initialPath)) }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorDetail by remember { mutableStateOf("") }
    var permissionRequired by remember { mutableStateOf(false) }
    var viewMode by remember { mutableStateOf(settings.viewMode) }
    var sortMode by remember { mutableStateOf(settings.sortMode) }
    var sortMenu by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    val history = remember { ArrayDeque<Snapshot>() }
    val listState = rememberLazyGridState()
    val gridState = rememberLazyGridState()
    val firstItemRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val backRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    val sorted = remember(entries, sortMode) { FileSorter.sort(entries, sortMode) }
    val lanes = Layout.listLanes(breakpoint)
    val gridCols = Layout.gridColumns(breakpoint)

    fun load(target: String, showLoading: Boolean, announce: Boolean = false) {
        val src = source ?: return
        scope.launch {
            if (showLoading) {
                loading = true
                entries = emptyList()
            } else {
                refreshing = true
            }
            error = null
            errorDetail = ""
            permissionRequired = false
            try {
                val result = withContext(Dispatchers.IO) { container.repository.list(src, target) }
                entries = result
                path = target
                if (announce) Toast.makeText(context, "已刷新", Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
                val fe = e as? FsError
                if (fe?.kind == FsErrorKind.PERMISSION) permissionRequired = true
                error = when (fe?.kind) {
                    FsErrorKind.PERMISSION -> FsErrorText.PERMISSION
                    FsErrorKind.AUTH -> FsErrorText.AUTH
                    FsErrorKind.TIMEOUT -> FsErrorText.TIMEOUT
                    FsErrorKind.NOT_FOUND -> FsErrorText.NOT_FOUND
                    FsErrorKind.NETWORK -> FsErrorText.NETWORK
                    else -> fe?.message?.takeIf { it.isNotBlank() } ?: FsErrorText.NETWORK
                }
                errorDetail = fe?.message?.takeIf { it.isNotBlank() } ?: ""
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    LaunchedEffect(sourceId, reloadTick) {
        if (source == null) {
            loading = false
            error = "来源不存在"
            return@LaunchedEffect
        }
        // 使用当前 path（从预览页返回时为 rememberSaveable 恢复的目录）
        load(path, showLoading = true)
    }

    // 列表加载完成后把焦点放到首个文件（从视频/图片页返回后遥控器能直接继续操作）；
    // 加载中/空目录/错误态由 tvFocusGuard 兜底聚焦页头返回按钮，焦点永不丢失。
    var wasLoading by remember { mutableStateOf(true) }
    LaunchedEffect(loading, sorted.size, tvMode) {
        if (wasLoading && !loading && tvMode && sorted.isNotEmpty()) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { firstItemRequester.requestFocus() }
        }
        wasLoading = loading
    }

    fun openDirectory(target: String) {
        val index = if (viewMode == ViewMode.LIST) listState.firstVisibleItemIndex else gridState.firstVisibleItemIndex
        val offset = if (viewMode == ViewMode.LIST) listState.firstVisibleItemScrollOffset else gridState.firstVisibleItemScrollOffset
        if (history.size >= 32) history.removeFirst()
        history.addLast(Snapshot(path, entries, index, offset))
        load(target, showLoading = true)
    }

    fun goUp(): Boolean {
        val parent = PathGuard.parent(path)
        if (parent == path) return false
        val snap = history.lastOrNull()
        if (snap != null && snap.path == parent) {
            history.removeLast()
            path = snap.path
            entries = snap.entries
            error = null
            errorDetail = ""
            permissionRequired = false
            loading = false
            scope.launch {
                if (viewMode == ViewMode.LIST) listState.scrollToItem(snap.scrollIndex, snap.scrollOffset)
                else gridState.scrollToItem(snap.scrollIndex, snap.scrollOffset)
            }
        } else {
            load(parent, showLoading = true)
        }
        return true
    }

    fun handleBack(): Boolean = if (path != "/") goUp() else false

    fun openEntry(entry: FileEntry) {
        val src = source ?: return
        if (entry.isDirectory) {
            openDirectory(PathGuard.join(path, entry.name))
            return
        }
        val doc = DocParams(sourceId = src.id, path = entry.path, name = entry.name, kind = entry.kind, size = entry.size)
        when (entry.kind) {
            PreviewKind.VIDEO -> onOpenVideo(MediaParams(src.id, entry.path, entry.name, entry.kind, entry.size))
            PreviewKind.AUDIO -> onOpenAudio(MediaParams(src.id, entry.path, entry.name, entry.kind, entry.size))
            PreviewKind.IMAGE -> onOpenImage(doc)
            PreviewKind.TEXT -> onOpenText(doc)
            PreviewKind.PDF, PreviewKind.DOCX, PreviewKind.XLSX, PreviewKind.PPTX -> onOpenDoc(doc)
            else -> onOpenInfo(doc)
        }
    }

    // 系统返回键：在子目录时先按目录历史返回上一层
    androidx.activity.compose.BackHandler(enabled = path != "/") {
        if (!goUp()) onBack()
    }

    Column(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            overlayOpen = sortMenu,
            contentKey = listOf(path, sorted.size, loading, error, viewMode),
            requesters = arrayOf(firstItemRequester, backRequester)
        )
    ) {
        PageHeader(
            title = source?.name ?: "浏览",
            subtitle = path,
            onBack = { if (!handleBack()) onBack() },
            backFocusRequester = backRequester
        ) {
            RoundIconButton(
                if (viewMode == ViewMode.LIST) Icons.Default.GridView else Icons.Default.ViewList,
                "切换视图"
            ) {
                viewMode = if (viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
                container.settingsStore.setViewMode(viewMode)
            }
            Spacer(Modifier.width(6.dp))
            RoundIconButton(Icons.Default.Refresh, "刷新") { load(path, showLoading = entries.isEmpty(), announce = true) }
            Spacer(Modifier.width(6.dp))
            Box {
                RoundIconButton(Icons.Default.Sort, "排序") { sortMenu = true }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    SortMode.all().forEach { mode ->
                        TvDropdownMenuItem(
                            text = {
                                Text(
                                    SortMode.label(mode),
                                    color = if (mode == sortMode) MaterialTheme.colorScheme.primary else Color.Unspecified,
                                    fontWeight = if (mode == sortMode) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                sortMenu = false
                                sortMode = mode
                                container.settingsStore.setSortMode(mode)
                            }
                        )
                    }
                }
            }
        }

        // 面包屑
        val segments = PathGuard.segments(path)
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item {
                val shape = RoundedCornerShape(8.dp)
                Text(
                    source?.name ?: "/",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (segments.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clip(shape).tvRowFocus(shape).clickable {
                        while (path != "/") goUp()
                    }.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            itemsIndexed(segments) { i, seg ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("/", color = MaterialTheme.colorScheme.outline)
                    val target = "/" + segments.take(i + 1).joinToString("/")
                    val shape = RoundedCornerShape(8.dp)
                    Text(
                        seg,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (i == segments.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clip(shape).tvRowFocus(shape).clickable {
                            if (target != path) {
                                if (target == PathGuard.parent(path)) {
                                    goUp()
                                } else {
                                    history.clear()
                                    load(target, showLoading = true)
                                }
                            }
                        }.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 项数 + 当前排序
        if (!loading && error == null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${sorted.size} 项", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                val sortShape = RoundedCornerShape(8.dp)
                Text(
                    SortMode.label(sortMode),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clip(sortShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .tvRowFocus(sortShape)
                        .clickable { sortMenu = true }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        if (refreshing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }

        when {
            loading -> LoadingState("正在读取目录…")
            error != null -> EmptyState(
                icon = Icons.Default.Folder,
                title = error ?: FsErrorText.NETWORK,
                detail = when {
                    permissionRequired -> "Android 需要你重新授权该目录的访问权限"
                    errorDetail.isNotEmpty() && errorDetail != error -> errorDetail
                    else -> ""
                },
                modifier = Modifier.weight(1f)
            ) {
                if (permissionRequired) {
                    TvButton(onClick = { onEditSource(sourceId) }) { Text("重新选择目录") }
                } else {
                    TvButton(onClick = { load(path, showLoading = true) }) { Text("重试") }
                }
            }
            sorted.isEmpty() -> EmptyState(
                icon = Icons.Default.Folder,
                title = FsErrorText.EMPTY,
                detail = "这个目录里还没有文件",
                modifier = Modifier.weight(1f)
            )
            else -> PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { load(path, showLoading = false, announce = true) },
                modifier = Modifier.weight(1f)
            ) {
                if (viewMode == ViewMode.LIST) {
                    LazyVerticalGrid(
                        state = listState,
                        columns = GridCells.Fixed(lanes),
                        modifier = Modifier.fillMaxSize().focusGroup(),
                        contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        gridItems(sorted, key = { _, e -> e.path }) { index, entry ->
                            FileRow(
                                entry, source, tvMode,
                                modifier = if (index == 0) Modifier.focusRequester(firstItemRequester) else Modifier,
                                onClick = { openEntry(entry) }
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(gridCols),
                        modifier = Modifier.fillMaxSize().focusGroup(),
                        contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        gridItems(sorted, key = { _, e -> e.path }) { index, entry ->
                            FileGridItem(
                                entry, source, tvMode,
                                modifier = if (index == 0) Modifier.focusRequester(firstItemRequester) else Modifier,
                                onClick = { openEntry(entry) }
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun iconFor(entry: FileEntry): ImageVector = when {
    entry.isDirectory -> Icons.Default.Folder
    entry.kind == PreviewKind.VIDEO -> Icons.Default.Movie
    entry.kind == PreviewKind.AUDIO -> Icons.Default.AudioFile
    entry.kind == PreviewKind.IMAGE -> Icons.Default.Image
    entry.kind == PreviewKind.PDF -> Icons.Default.PictureAsPdf
    entry.kind == PreviewKind.DOCX || entry.kind == PreviewKind.XLSX || entry.kind == PreviewKind.PPTX || entry.kind == PreviewKind.TEXT ->
        Icons.Default.Description
    else -> Icons.AutoMirrored.Filled.InsertDriveFile
}

@Composable
private fun FileRow(
    entry: FileEntry,
    source: FileSource?,
    tvMode: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .focusRing(shape, tvMode, MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumbnail(entry, source, Modifier.size(48.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = if (entry.isDirectory) Fmt.dateTime(entry.lastModified)
            else "${Fmt.size(entry.size)} · ${Fmt.dateTime(entry.lastModified)}"
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun FileGridItem(
    entry: FileEntry,
    source: FileSource?,
    tvMode: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .focusRing(shape, tvMode, MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Thumbnail(entry, source, Modifier.fillMaxWidth().aspectRatio(1f))
        Spacer(Modifier.height(6.dp))
        Text(entry.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Thumbnail(entry: FileEntry, source: FileSource?, modifier: Modifier = Modifier) {
    var bitmap by remember(entry.path) { mutableStateOf<Bitmap?>(null) }
    val showImage = !entry.isDirectory && entry.kind == PreviewKind.IMAGE && source != null
    DisposableEffect(entry.path, source?.id) {
        if (showImage && source != null) {
            val cached = ThumbnailService.cached(source.id, entry.path)
            if (cached != null) {
                bitmap = cached
            } else {
                ThumbnailService.request(source, entry) { bmp -> bitmap = bmp }
            }
        }
        onDispose { }
    }
    Box(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = entry.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
            )
        } else {
            Icon(iconFor(entry), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
        }
    }
}
