package com.cctomato.tv.ui.iptv

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.model.IptvChannel
import com.cctomato.tv.model.PlayHistoryRecord
import com.cctomato.tv.model.PlayHistoryScope
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.server.PairingForm
import com.cctomato.tv.server.PairingPage
import com.cctomato.tv.server.PairingServer
import com.cctomato.tv.ui.Breakpoint
import com.cctomato.tv.ui.Layout
import com.cctomato.tv.ui.MediaParams
import com.cctomato.tv.ui.components.EmptyState
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.util.BusKeys
import com.cctomato.tv.util.EpgIndex
import com.cctomato.tv.util.EpgRepository
import com.cctomato.tv.util.EventBus
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.IptvParser
import com.cctomato.tv.util.Logger
import com.cctomato.tv.util.QrCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** 共享 HTTP 客户端（避免每次刷新都新建线程池） */
private val iptvHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
}

/** IPTV 页（对齐鸿蒙 IptvPage：m3u/txt 解析、分组、EPG 台标、播放记录、扫码填写） */
@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun IptvScreen(
    onOpenVideo: (MediaParams) -> Unit,
    breakpoint: Breakpoint,
    tvMode: Boolean
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wide = Layout.isWide(breakpoint)
    val settingsRevision by container.settingsStore.revision.collectAsState()
    val settings = remember(settingsRevision) { container.settings() }
    var channels by remember { mutableStateOf(container.iptvStore.list()) }
    var groups by remember { mutableStateOf(IptvParser.group(channels)) }
    var selectedGroup by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var epg by remember { mutableStateOf(EpgIndex()) }
    var history by remember { mutableStateOf(container.playHistoryStore.list(PlayHistoryScope.IPTV)) }
    var showHistory by remember { mutableStateOf(false) }
    var pairingVisible by remember { mutableStateOf(false) }
    var pairingUrl by remember { mutableStateOf("") }
    var pairingError by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pairingServer by remember { mutableStateOf<PairingServer?>(null) }
    val playlistUrl = settings.iptvUrl
    var loadedUrl by remember { mutableStateOf("") }
    // EPG 加载令牌：新请求会覆盖旧请求的结果
    val epgToken = remember { IntArray(1) }

    /** EPG 台标异步加载：不阻塞频道列表显示（EPG 可能数 MB，下载耗时明显） */
    fun loadEpg(url: String) {
        if (url.isEmpty()) {
            epgToken[0]++
            epg = EpgIndex()
            return
        }
        val myToken = epgToken[0] + 1
        epgToken[0] = myToken
        scope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { EpgRepository.load(url) }
            } catch (e: Exception) {
                EpgIndex()
            }
            if (myToken == epgToken[0]) epg = loaded
        }
    }

    fun refreshFromUrl() {
        val target = container.settings().iptvUrl
        if (target.isEmpty()) {
            error = "请先在设置中填写 IPTV 播放列表地址"
            return
        }
        loading = true
        error = null
        scope.launch {
            try {
                val content = withContext(Dispatchers.IO) {
                    val req = Request.Builder().url(target).header("User-Agent", "Mozilla/5.0 (Linux; Android) TomatoTV/1.9").build()
                    iptvHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        resp.body?.string() ?: ""
                    }
                }
                val parsed = IptvParser.parse(content)
                if (parsed.isEmpty()) throw IllegalStateException("未解析到频道，请检查文件格式")
                withContext(Dispatchers.IO) { container.iptvStore.replaceAll(parsed) }
                channels = parsed
                groups = IptvParser.group(parsed)
                selectedGroup = 0
                loadedUrl = target
                // EPG 地址：设置里的 epgUrl 优先，其次 m3u 头部 x-tvg-url（对齐鸿蒙）；异步加载不阻塞列表
                val epgUrl = container.settings().epgUrl.ifEmpty { IptvParser.epgUrl(content) }
                loadEpg(epgUrl)
                Logger.info("Iptv", "已解析 ${parsed.size} 个频道，${groups.size} 个分组")
            } catch (e: Exception) {
                error = when {
                    e.message?.contains("未解析") == true -> e.message
                    else -> "读取播放列表失败，请检查链接或网络"
                }
            } finally {
                loading = false
            }
        }
    }

    // 进入页面 / 设置变化：按设置的 IPTV 地址加载或清空；EPG 地址变化时重新加载台标
    LaunchedEffect(playlistUrl, settingsRevision) {
        if (playlistUrl.isEmpty()) {
            if (channels.isNotEmpty()) {
                withContext(Dispatchers.IO) { container.iptvStore.replaceAll(emptyList()) }
                channels = emptyList()
                groups = emptyList()
            }
            loadedUrl = ""
            loadEpg("")
            return@LaunchedEffect
        }
        if (playlistUrl != loadedUrl || channels.isEmpty()) {
            refreshFromUrl()
        } else if (container.settings().epgUrl.isNotEmpty()) {
            loadEpg(container.settings().epgUrl)
        }
    }

    // 播放记录在其他页面变化时刷新
    LaunchedEffect(Unit) {
        launch {
            EventBus.events.collect { key ->
                if (key == BusKeys.PLAY_HISTORY_CHANGED) {
                    history = container.playHistoryStore.list(PlayHistoryScope.IPTV)
                }
            }
        }
    }

    fun stopPairing() {
        pairingServer?.stopServer()
        pairingServer = null
        pairingVisible = false
        pairingUrl = ""
        qrBitmap = null
    }

    DisposableEffect(Unit) { onDispose { pairingServer?.stopServer() } }

    fun openPairing() {
        pairingError = ""
        qrBitmap = null
        pairingUrl = ""
        pairingVisible = true
        val page = PairingPage(
            title = "番茄TV IPTV 播放列表",
            hint = "填写 m3u / m3u8 / txt 播放列表地址后提交，提交后本链接失效。",
            label = "播放列表地址",
            placeholder = "https://example.com/channels.m3u"
        )
        val server = PairingServer(
            handler = { form: PairingForm ->
                if (form.url.isNotBlank()) {
                    container.settingsStore.setIptvUrl(form.url.trim())
                    refreshFromUrl()
                }
            },
            onSubmitted = {
                scope.launch {
                    Toast.makeText(context, "已填入 IPTV 播放列表地址", Toast.LENGTH_SHORT).show()
                    delay(400)
                    stopPairing()
                }
            },
            page = page
        )
        pairingServer = server
        scope.launch {
            try {
                val session = withContext(Dispatchers.IO) { server.startServer() }
                pairingUrl = session.url
                qrBitmap = withContext(Dispatchers.Default) { QrCode.encode(session.url, 640) }
            } catch (err: Exception) {
                pairingError = "无法启动局域网服务，请检查网络后重试"
            }
        }
    }

    fun playChannel(channel: IptvChannel) {
        val max = container.settings().iptvHistoryLimit
        if (max > 0) {
            container.playHistoryStore.add(
                PlayHistoryScope.IPTV,
                PlayHistoryRecord(
                    key = "iptv|${channel.url}",
                    title = channel.name,
                    streamUrl = channel.url,
                    path = channel.url,
                    hideToolbar = true,
                    playedAt = System.currentTimeMillis()
                ),
                max
            )
        }
        history = container.playHistoryStore.list(PlayHistoryScope.IPTV)
        onOpenVideo(MediaParams(path = channel.url, name = channel.name, kind = PreviewKind.VIDEO, streamUrl = channel.url, hideToolbar = true, iptv = true))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PageHeader(title = "IPTV") {
            IconButton(onClick = { showHistory = true }) { Icon(Icons.Default.History, contentDescription = "IPTV 播放记录") }
            IconButton(onClick = { refreshFromUrl() }, enabled = !loading) { Icon(Icons.Default.Refresh, contentDescription = "刷新播放列表") }
            if (wide) {
                IconButton(onClick = { openPairing() }) { Icon(Icons.Default.QrCode2, contentDescription = "手机扫码填写") }
            }
        }

        when {
            loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(10.dp))
                    Text("正在解析播放列表…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            error != null -> EmptyState(
                icon = Icons.Default.LiveTv,
                title = error ?: "读取失败",
                detail = "在设置中填写 IPTV 播放列表地址（m3u/m3u8/txt）后刷新",
                modifier = Modifier.weight(1f)
            ) {
                OutlinedButton(onClick = { refreshFromUrl() }) { Text("重试") }
            }
            channels.isEmpty() -> EmptyState(
                icon = Icons.Default.LiveTv,
                title = "还没有 IPTV 频道",
                detail = "在设置中填写 IPTV 播放列表地址，或使用手机扫码填写",
                modifier = Modifier.weight(1f)
            ) {
                OutlinedButton(onClick = { if (wide) openPairing() else refreshFromUrl() }) { Text(if (wide) "手机扫码填写" else "刷新") }
            }
            else -> {
                // 分组 chips
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(groups) { i, group ->
                        FilterChip(
                            selected = i == selectedGroup,
                            onClick = { selectedGroup = i },
                            label = { Text("${group.first} (${group.second.size})") }
                        )
                    }
                }
                val list = groups.getOrNull(selectedGroup)?.second ?: emptyList()
                if (wide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        // 左侧分类栏
                        LazyColumn(modifier = Modifier.width(180.dp).fillMaxHeight(), contentPadding = PaddingValues(8.dp)) {
                            itemsIndexed(groups) { i, group ->
                                Text(
                                    "${group.first} (${group.second.size})",
                                    fontWeight = if (i == selectedGroup) FontWeight.Bold else FontWeight.Normal,
                                    color = if (i == selectedGroup) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth().clickable { selectedGroup = i }.padding(horizontal = 10.dp, vertical = 12.dp)
                                )
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentPadding = PaddingValues(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(list, key = { it.url + it.name }) { channel ->
                                ChannelRow(channel, epg, tvMode, onClick = { playChannel(channel) })
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(list, key = { it.url + it.name }) { channel ->
                            ChannelRow(channel, epg, tvMode, onClick = { playChannel(channel) })
                        }
                    }
                }
            }
        }
    }

    if (showHistory) {
        ModalBottomSheet(onDismissRequest = { showHistory = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("IPTV 播放记录", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    if (history.isNotEmpty()) TextButton(onClick = {
                        container.playHistoryStore.clear(PlayHistoryScope.IPTV)
                        history = emptyList()
                    }) { Text("清空") }
                }
                if (history.isEmpty()) {
                    Text("暂无播放记录", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
                } else {
                    LazyColumn(modifier = Modifier.height(420.dp)) {
                        items(history, key = { it.key }) { record ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    showHistory = false
                                    onOpenVideo(MediaParams(path = record.streamUrl, name = record.title, kind = PreviewKind.VIDEO, streamUrl = record.streamUrl, hideToolbar = true, iptv = true))
                                }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(record.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(Fmt.dateTime(record.playedAt), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = {
                                    container.playHistoryStore.remove(PlayHistoryScope.IPTV, record.key)
                                    history = container.playHistoryStore.list(PlayHistoryScope.IPTV)
                                }) { Icon(Icons.Default.Delete, contentDescription = "删除记录") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (pairingVisible) {
        ModalBottomSheet(onDismissRequest = { stopPairing() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("手机扫码填写", style = MaterialTheme.typography.titleLarge)
                val bmp = qrBitmap
                if (bmp != null) {
                    androidx.compose.foundation.Image(bitmap = bmp.asImageBitmap(), contentDescription = "二维码", modifier = Modifier.size(260.dp))
                } else if (pairingError.isEmpty()) {
                    CircularProgressIndicator()
                }
                if (pairingError.isNotEmpty()) Text(pairingError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                if (pairingUrl.isNotEmpty()) Text(pairingUrl, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("手机与大屏需在同一局域网；提交后本链接立即失效，关闭此窗口会停止服务。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ChannelRow(channel: IptvChannel, epg: EpgIndex, tvMode: Boolean, onClick: () -> Unit) {
    val logo = channel.logo.ifEmpty { epg.iconFor(channel.tvgId, channel.name) }
    val shape = RoundedCornerShape(14.dp)
    Card(
        onClick = onClick,
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().focusRing(shape, tvMode, MaterialTheme.colorScheme.primary)
    ) {
        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (logo.isNotEmpty()) {
                AsyncImage(
                    model = logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(40.dp)
                )
            } else {
                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.LiveTv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(channel.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (channel.group.isNotEmpty()) {
                    Text(channel.group, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            Icon(Icons.Default.PlayArrow, contentDescription = "播放", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
