package com.cctomato.tv.ui.home

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.model.PlayHistoryRecord
import com.cctomato.tv.model.PlayHistoryScope
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.model.SourceFactory
import com.cctomato.tv.model.SourceType
import com.cctomato.tv.ui.Breakpoint
import com.cctomato.tv.ui.Layout
import com.cctomato.tv.ui.MediaParams
import com.cctomato.tv.ui.components.EmptyState
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.RoundIconButton
import com.cctomato.tv.ui.components.Tag
import com.cctomato.tv.ui.components.TvButton
import com.cctomato.tv.ui.components.TvDropdownMenuItem
import com.cctomato.tv.ui.components.TvIconButton
import com.cctomato.tv.ui.components.TvTextButton
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.ui.components.tvFocusRing
import com.cctomato.tv.ui.components.tvRowFocus
import com.cctomato.tv.util.BusKeys
import com.cctomato.tv.util.EventBus
import com.cctomato.tv.util.Fmt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onOpenBrowse: (String, String) -> Unit,
    onEditSource: (String, SourceType, Boolean) -> Unit,
    onOpenVideo: (MediaParams) -> Unit,
    onOpenAudio: (MediaParams) -> Unit,
    breakpoint: Breakpoint,
    tvMode: Boolean
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf(container.sources()) }
    var history by remember { mutableStateOf(container.playHistoryStore.list(PlayHistoryScope.STORAGE)) }
    var showHistory by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<FileSource?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val wide = Layout.isWide(breakpoint)
    val cardCols = Layout.cardColumns(breakpoint)
    val firstCardRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val fabRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val emptyAddRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    fun reload() {
        sources = container.sources()
        history = container.playHistoryStore.list(PlayHistoryScope.STORAGE)
    }

    LaunchedEffect(Unit) {
        launch {
            EventBus.events.collect { key ->
                if (key == BusKeys.SOURCES_CHANGED || key == BusKeys.PLAY_HISTORY_CHANGED ||
                    key == BusKeys.SETTINGS_CHANGED
                ) reload()
            }
        }
    }

    // 选择本机媒体文件直接播放（对应鸿蒙 HomePage.pickAndPlayLocal）
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                }
            }.getOrNull()
                ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                ?: "video"
            val kind = FileKinds.kindOf(name)
            if (kind != PreviewKind.VIDEO && kind != PreviewKind.AUDIO) {
                Toast.makeText(context, "请选择视频或音频文件", Toast.LENGTH_SHORT).show()
            } else {
                try {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {
                }
                val source = SourceFactory.blank(SourceType.LOCAL).copy(
                    id = "picked_${System.currentTimeMillis()}",
                    name = name,
                    localUri = uri.toString()
                )
                container.putTransientSource(source)
                // 单文件来源：LocalFs 支持 content:// document URI，path 用 "/<文件名>" 指向该文件。
                val param = MediaParams(
                    sourceId = source.id, path = "/$name",
                    name = name, kind = kind, size = 0, pickedLocal = true
                )
                if (kind == PreviewKind.VIDEO) onOpenVideo(param) else onOpenAudio(param)
            }
        }
    }

    Box(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            overlayOpen = showHistory || pendingDelete != null || menuFor != null,
            contentKey = listOf(sources.size, history.size, showHistory, pendingDelete != null),
            requesters = arrayOf(firstCardRequester, emptyAddRequester, fabRequester)
        )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PageHeader(title = "存储库") {
                RoundIconButton(Icons.Default.History, "播放记录") { showHistory = true }
                Spacer(Modifier.width(8.dp))
                RoundIconButton(Icons.Default.PlaylistPlay, "播放本机文件") {
                    picker.launch(arrayOf("video/*", "audio/*"))
                }
                Spacer(Modifier.width(8.dp))
            }

            if (sources.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.FolderOpen,
                    title = "还没有存储",
                    detail = "添加一个本地或网络存储，开始浏览你的媒体文件",
                    modifier = Modifier.weight(1f)
                ) {
                    com.cctomato.tv.ui.components.TvButton(
                        onClick = { onEditSource("", SourceType.WEBDAV, true) },
                        modifier = Modifier.focusRequester(emptyAddRequester)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("添加存储")
                    }
                }
            } else {
                val continueRecord = history.firstOrNull()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (wide) cardCols else 1),
                    modifier = Modifier.weight(1f).focusGroup(),
                    contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (continueRecord != null) {
                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            ContinueCard(
                                continueRecord,
                                modifier = Modifier.focusRequester(firstCardRequester)
                            ) {
                                onOpenVideo(MediaParams(continueRecord.sourceId, continueRecord.path, continueRecord.title, PreviewKind.VIDEO, 0))
                            }
                        }
                    }
                    itemsIndexed(sources, key = { _, it -> it.id }) { index, source ->
                        SourceCard(
                            source = source,
                            tvMode = tvMode,
                            focusRequester = if (index == 0 && continueRecord == null) firstCardRequester else null,
                            onClick = { onOpenBrowse(source.id, "/") },
                            onEdit = { onEditSource(source.id, source.type, false) },
                            onDuplicate = { container.sourceStore.duplicate(source); reload() },
                            onDelete = { pendingDelete = source },
                            onMenu = { menuFor = if (menuFor == source.id) null else source.id },
                            menuOpen = menuFor == source.id,
                            onDismissMenu = { menuFor = null }
                        )
                    }
                }
            }
        }

        // 固定「添加存储」主按钮（大屏可按设置左右）
        val alignLeft = container.settings().addButtonLeft && wide
        ExtendedFloatingActionButton(
            onClick = { onEditSource("", SourceType.WEBDAV, true) },
            modifier = Modifier
                .align(if (alignLeft) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(20.dp)
                .focusRequester(fabRequester)
                .tvFocusRing(RoundedCornerShape(16.dp)),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = Color.White
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("添加存储")
        }
    }

    if (showHistory) {
        ModalBottomSheet(onDismissRequest = { showHistory = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            val firstHistoryRequester = remember { androidx.compose.ui.focus.FocusRequester() }
            androidx.compose.runtime.LaunchedEffect(showHistory, history.size) {
                if (tvMode && history.isNotEmpty()) {
                    androidx.compose.runtime.withFrameNanos { }
                    runCatching { firstHistoryRequester.requestFocus() }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("播放记录", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    if (history.isNotEmpty()) {
                        TvTextButton(onClick = {
                            container.playHistoryStore.clear(PlayHistoryScope.STORAGE)
                            reload()
                        }) { Text("清空") }
                    }
                    TvTextButton(onClick = { showHistory = false }) { Text("关闭") }
                }
                if (history.isEmpty()) {
                    Text("暂无播放记录", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
                } else {
                    LazyColumn(
                        modifier = Modifier.height(420.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(history, key = { _, record -> record.key }) { index, record ->
                            val rowShape = RoundedCornerShape(10.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (index == 0) Modifier.focusRequester(firstHistoryRequester) else Modifier)
                                    .tvRowFocus(rowShape)
                                    .clickable {
                                        showHistory = false
                                        onOpenVideo(MediaParams(record.sourceId, record.path, record.title, PreviewKind.VIDEO, 0))
                                    }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(record.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                                    Text(Fmt.dateTime(record.playedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TvIconButton(onClick = {
                                    container.playHistoryStore.remove(PlayHistoryScope.STORAGE, record.key)
                                    reload()
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除记录")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { source ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除存储") },
            text = { Text("确定删除「${source.name}」？该操作不会删除远端文件。") },
            confirmButton = {
                TvTextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        container.sourceStore.remove(source.id)
                        container.invalidateSource(source.id)
                        reload()
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = { TvTextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun ContinueCard(
    record: PlayHistoryRecord,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = shape,
        modifier = modifier.fillMaxWidth().tvFocusRing(shape)
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("继续播放", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(record.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Fmt.dateTime(record.playedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SourceCard(
    source: FileSource,
    tvMode: Boolean,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onMenu: () -> Unit,
    menuOpen: Boolean,
    onDismissMenu: () -> Unit
) {
    val icon: ImageVector = when (source.type) {
        SourceType.LOCAL -> Icons.Default.Folder
        SourceType.WEBDAV -> Icons.Default.Cloud
        SourceType.SMB -> Icons.Default.Dns
        SourceType.FTP -> Icons.Default.Storage
    }
    val shape = RoundedCornerShape(20.dp)
    val menuRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var wasMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(menuOpen) {
        // 菜单从打开变为关闭时把焦点还给卡片；首次组合（menuOpen=false）不能抢焦点
        if (wasMenuOpen && !menuOpen && tvMode) {
            runCatching { menuRequester.requestFocus() }
        }
        wasMenuOpen = menuOpen
    }
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier
            .fillMaxWidth()
            .focusRing(shape, tvMode, MaterialTheme.colorScheme.primary)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onMenu)
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(52.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(source.name.ifEmpty { SourceFactory.typeLabel(source.type) }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Tag(SourceFactory.typeLabel(source.type))
                    if (source.builtIn) {
                        Spacer(Modifier.width(4.dp))
                        Tag("内置")
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    SourceFactory.displayAddress(source),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                TvIconButton(
                    onClick = onMenu,
                    modifier = Modifier.focusRequester(menuRequester)
                ) { Icon(Icons.Default.MoreVert, contentDescription = "更多操作") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = onDismissMenu) {
                    TvDropdownMenuItem(text = { Text("编辑") }, onClick = { onDismissMenu(); onEdit() })
                    TvDropdownMenuItem(text = { Text("复制") }, onClick = { onDismissMenu(); onDuplicate() })
                    if (!source.builtIn) {
                        TvDropdownMenuItem(text = { Text("删除", color = MaterialTheme.colorScheme.primary) }, onClick = { onDismissMenu(); onDelete() })
                    }
                }
            }
        }
    }
}
