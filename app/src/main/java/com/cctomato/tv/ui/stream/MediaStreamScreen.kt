package com.cctomato.tv.ui.stream

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.model.StreamLink
import com.cctomato.tv.server.PairingForm
import com.cctomato.tv.server.PairingPage
import com.cctomato.tv.server.PairingServer
import com.cctomato.tv.ui.MediaParams
import com.cctomato.tv.ui.components.EmptyState
import com.cctomato.tv.ui.Breakpoint
import com.cctomato.tv.ui.Layout
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.IptvParser
import com.cctomato.tv.util.QrCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 流媒体页（对齐鸿蒙 MediaStreamPage：地址输入、最近链接、扫码填写） */
@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun MediaStreamScreen(
    onOpenVideo: (MediaParams) -> Unit,
    breakpoint: Breakpoint
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvMode = com.cctomato.tv.ui.components.LocalTvFocus.current
    val playButtonRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var url by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(container.streamHistoryStore.list()) }
    var pairingVisible by remember { mutableStateOf(false) }
    var pairingUrl by remember { mutableStateOf("") }
    var pairingError by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pairingServer by remember { mutableStateOf<PairingServer?>(null) }

    fun stopPairing() {
        pairingServer?.stopServer()
        pairingServer = null
        pairingVisible = false
        pairingUrl = ""
        qrBitmap = null
    }

    DisposableEffect(Unit) {
        onDispose { pairingServer?.stopServer() }
    }

    fun play(target: String, remember: Boolean) {
        val clean = target.trim()
        if (clean.isEmpty()) {
            Toast.makeText(context, "请输入流媒体地址", Toast.LENGTH_SHORT).show()
            return
        }
        if (!IptvParser.isUrl(clean)) {
            Toast.makeText(context, "地址格式不正确，请以 http(s)/rtsp/rtmp 等开头", Toast.LENGTH_SHORT).show()
            return
        }
        if (remember) {
            container.streamHistoryStore.add(nameOf(clean), clean)
            history = container.streamHistoryStore.list()
        }
        onOpenVideo(MediaParams(path = clean, name = nameOf(clean), kind = com.cctomato.tv.model.PreviewKind.VIDEO, streamUrl = clean))
    }

    fun openPairing() {
        pairingError = ""
        qrBitmap = null
        pairingUrl = ""
        pairingVisible = true
        val page = PairingPage(
            title = "番茄TV 流媒体地址",
            hint = "填写网络流媒体地址后提交，提交后本链接失效。",
            label = "流媒体地址",
            placeholder = "https://example.com/live.m3u8"
        )
        val server = PairingServer(
            handler = { form: PairingForm -> url = form.url.trim() },
            onSubmitted = {
                scope.launch {
                    Toast.makeText(context, "已填入流媒体地址，请核对后打开链接", Toast.LENGTH_SHORT).show()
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
                if (qrBitmap == null) pairingError = "地址过长，无法生成二维码，请手动输入下面的地址"
            } catch (err: Exception) {
                pairingError = "无法启动局域网服务，请检查网络后重试"
            }
        }
    }

    Column(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            overlayOpen = pairingVisible,
            contentKey = listOf(history.size, pairingVisible),
            requesters = arrayOf(playButtonRequester)
        ).verticalScroll(rememberScrollState())
    ) {
        PageHeader(title = "流媒体")
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("流媒体地址") },
                placeholder = { Text("https://example.com/live.m3u8") },
                leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().focusRing(RoundedCornerShape(14.dp), tvMode, MaterialTheme.colorScheme.primary)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.cctomato.tv.ui.components.TvOutlinedButton(
                    onClick = { play(url, true) },
                    modifier = Modifier.weight(1f).height(48.dp).focusRequester(playButtonRequester),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("打开播放")
                }
                if (Layout.isWide(breakpoint)) {
                    com.cctomato.tv.ui.components.TvOutlinedButton(
                        onClick = { openPairing() },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("手机扫码填写")
                    }
                }
            }
            // 协议快捷 chip：点击改写地址前缀（对齐鸿蒙 MediaStreamPage.applyProtocol）
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("HTTP", "RTSP", "RTMP", "UDP").forEach { protocol ->
                    com.cctomato.tv.ui.components.TvOutlinedButton(
                        onClick = { url = applyProtocol(url, protocol) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) { Text(protocol, fontSize = 12.sp) }
                }
            }
            Text("支持 HTTP(S)、RTSP、RTMP、UDP 等常见流媒体地址。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Spacer(Modifier.height(4.dp))
            Text("最近链接", style = MaterialTheme.typography.titleMedium)
            if (history.isEmpty()) {
                EmptyState(icon = Icons.Default.Link, title = "暂无最近链接", detail = "打开过的流媒体地址会显示在这里", modifier = Modifier.height(220.dp))
            } else {
                history.forEach { link: StreamLink ->
                    Card(
                        onClick = { url = link.url },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier.fillMaxWidth().focusRing(RoundedCornerShape(16.dp), tvMode, MaterialTheme.colorScheme.primary)
                    ) {
                        Row(modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(link.name.ifEmpty { link.url }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(link.url, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(Fmt.dateTime(link.at), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            com.cctomato.tv.ui.components.TvIconButton(onClick = {
                                container.streamHistoryStore.remove(link.url)
                                history = container.streamHistoryStore.list()
                            }) { Icon(Icons.Default.Delete, contentDescription = "删除链接") }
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
                    androidx.compose.material3.CircularProgressIndicator()
                }
                if (pairingError.isNotEmpty()) Text(pairingError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                if (pairingUrl.isNotEmpty()) Text(pairingUrl, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("手机与大屏需在同一局域网；提交后本链接立即失效，关闭此窗口会停止服务。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun applyProtocol(current: String, protocol: String): String {
    val prefix = "${protocol.lowercase()}://"
    val index = current.indexOf("://")
    return if (index >= 0) prefix + current.substring(index + 3) else prefix + current
}

private fun nameOf(url: String): String {
    val clean = url.substringBefore('?')
    val slash = clean.lastIndexOf('/')
    var name = if (slash >= 0) clean.substring(slash + 1) else clean
    if (name.isEmpty()) name = "流媒体"
    return runCatching { java.net.URLDecoder.decode(name, "UTF-8") }.getOrDefault(name)
}
