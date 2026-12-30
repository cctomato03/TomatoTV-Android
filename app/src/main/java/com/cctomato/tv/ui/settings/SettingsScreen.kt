package com.cctomato.tv.ui.settings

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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.BuildConfig
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.data.cache.CacheStats
import com.cctomato.tv.model.AudioPlayMode
import com.cctomato.tv.server.PairingForm
import com.cctomato.tv.server.PairingPage
import com.cctomato.tv.server.PairingServer
import com.cctomato.tv.ui.Breakpoint
import com.cctomato.tv.ui.Layout
import com.cctomato.tv.ui.components.LocalTvFocus
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.TvButton
import com.cctomato.tv.ui.components.TvDropdownMenuItem
import com.cctomato.tv.ui.components.TvOutlinedButton
import com.cctomato.tv.ui.components.TvSlider
import com.cctomato.tv.ui.components.TvTextButton
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.ui.components.tvRowFocus
import com.cctomato.tv.util.BusKeys
import com.cctomato.tv.util.EventBus
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.QrCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页（对齐鸿蒙 SettingsPage：播放/历史记录/界面/IPTV/存储/关于） */
@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun SettingsScreen(
    onOpenCache: () -> Unit,
    breakpoint: Breakpoint
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wide = Layout.isWide(breakpoint)
    // 与 AppShell 一致：TV 设备 / 强制大屏布局 / 键盘输入模式都显示焦点环
    val tvMode = LocalTvFocus.current
    val revision by container.settingsStore.revision.collectAsState()
    val settings = remember(revision) { container.settings() }
    var playModeMenu by remember { mutableStateOf(false) }
    var defaultTabMenu by remember { mutableStateOf(false) }
    var showLicense by remember { mutableStateOf(false) }
    var cacheStats by remember { mutableStateOf(CacheStats()) }
    // 编辑弹层：none / iptv / epg / pairing
    var sheetMode by remember { mutableStateOf("none") }
    var draftUrl by remember { mutableStateOf("") }
    var pairingUrl by remember { mutableStateOf("") }
    var pairingError by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pairingServer by remember { mutableStateOf<PairingServer?>(null) }
    val firstSettingRequester = remember { FocusRequester() }
    val playModeButtonRequester = remember { FocusRequester() }
    val defaultTabButtonRequester = remember { FocusRequester() }

    LaunchedEffect(revision) {
        cacheStats = withContext(Dispatchers.IO) { container.cache.stats() }
    }

    fun stopPairing() {
        pairingServer?.stopServer()
        pairingServer = null
        pairingUrl = ""
        qrBitmap = null
        pairingError = ""
    }

    DisposableEffect(Unit) { onDispose { pairingServer?.stopServer() } }

    fun openSheet(mode: String) {
        draftUrl = if (mode == "iptv") container.settings().iptvUrl else container.settings().epgUrl
        sheetMode = mode
    }

    fun closeSheet() {
        sheetMode = "none"
        stopPairing()
    }

    fun saveSheet() {
        val url = draftUrl.trim()
        if (url.isNotEmpty() && !url.contains("://")) {
            Toast.makeText(context, "请输入正确的链接地址", Toast.LENGTH_SHORT).show()
            return
        }
        if (sheetMode == "iptv") {
            if (url.isEmpty()) {
                Toast.makeText(context, "请输入 IPTV 播放列表链接", Toast.LENGTH_SHORT).show()
                return
            }
            container.settingsStore.setIptvUrl(url)
            Toast.makeText(context, "IPTV 源已保存并开始解析", Toast.LENGTH_SHORT).show()
        } else if (sheetMode == "epg") {
            container.settingsStore.setEpgUrl(url)
            Toast.makeText(context, "EPG 地址已保存", Toast.LENGTH_SHORT).show()
        }
        EventBus.emit(BusKeys.SETTINGS_CHANGED)
        sheetMode = "none"
    }

    fun openPairing() {
        stopPairing()
        sheetMode = "pairing"
        val page = PairingPage(
            title = "番茄TV IPTV 播放列表",
            hint = "填写 m3u / m3u8 / txt 播放列表地址后提交，提交后本链接失效。",
            label = "播放列表地址",
            placeholder = "https://example.com/playlist.m3u"
        )
        val server = PairingServer(
            handler = { form: PairingForm -> draftUrl = form.url.trim() },
            onSubmitted = {
                scope.launch {
                    Toast.makeText(context, "已填入 IPTV 地址，请核对后保存", Toast.LENGTH_SHORT).show()
                    delay(400)
                    stopPairing()
                    sheetMode = "iptv"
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

    val overlayOpen = sheetMode != "none" || showLicense || playModeMenu || defaultTabMenu

    Column(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            overlayOpen = overlayOpen,
            contentKey = listOf(revision, cacheStats.fileCount),
            requesters = arrayOf(firstSettingRequester)
        ).verticalScroll(rememberScrollState())
    ) {
        PageHeader(title = "设置")
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {

            SectionTitle("播放")
            SettingCard {
                SwitchRow(
                    "视频自动连播",
                    "同目录视频播完后自动播放下一部",
                    settings.videoAutoPlayNext,
                    modifier = Modifier.focusRequester(firstSettingRequester)
                ) { on ->
                    container.settingsStore.setVideoAutoPlayNext(on)
                }
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("音频播放模式", style = MaterialTheme.typography.bodyLarge)
                        Text(AudioPlayMode.label(settings.playMode), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column {
                        TvOutlinedButton(
                            onClick = { playModeMenu = true },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.focusRequester(playModeButtonRequester)
                        ) {
                            Text(AudioPlayMode.label(settings.playMode))
                        }
                        DropdownMenu(
                            expanded = playModeMenu,
                            onDismissRequest = {
                                playModeMenu = false
                                if (tvMode) runCatching { playModeButtonRequester.requestFocus() }
                            }
                        ) {
                            listOf(AudioPlayMode.LIST, AudioPlayMode.SINGLE, AudioPlayMode.SHUFFLE).forEach { mode ->
                                TvDropdownMenuItem(text = { Text(AudioPlayMode.label(mode)) }, onClick = {
                                    playModeMenu = false
                                    container.settingsStore.setPlayMode(mode)
                                    if (tvMode) runCatching { playModeButtonRequester.requestFocus() }
                                })
                            }
                        }
                    }
                }
            }

            SectionTitle("历史记录")
            SettingCard {
                SliderRow(
                    "存储库播放记录上限",
                    if (settings.storageHistoryLimit == 0) "不记录" else "${settings.storageHistoryLimit} 条",
                    settings.storageHistoryLimit, 0, 300
                ) { v -> container.settingsStore.setStorageHistoryLimit(v) }
                Divider()
                SliderRow(
                    "IPTV 播放记录上限",
                    if (settings.iptvHistoryLimit == 0) "不记录" else "${settings.iptvHistoryLimit} 条",
                    settings.iptvHistoryLimit, 0, 300
                ) { v -> container.settingsStore.setIptvHistoryLimit(v) }
                Text("设置为 0 时不记录；调整后仅影响之后新增的记录。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            SectionTitle("界面")
            SettingCard {
                SwitchRow("强制大屏布局", "按智慧屏形态显示：大卡片、焦点导航", settings.forceTvLayout) { on ->
                    container.settingsStore.setForceTvLayout(on)
                }
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("启动默认模块", style = MaterialTheme.typography.bodyLarge)
                        Text("下次启动时默认进入的页面", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column {
                        TvOutlinedButton(
                            onClick = { defaultTabMenu = true },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.focusRequester(defaultTabButtonRequester)
                        ) {
                            Text(tabLabel(settings.defaultTab))
                        }
                        DropdownMenu(
                            expanded = defaultTabMenu,
                            onDismissRequest = {
                                defaultTabMenu = false
                                if (tvMode) runCatching { defaultTabButtonRequester.requestFocus() }
                            }
                        ) {
                            listOf("library" to "存储库", "stream" to "流媒体", "iptv" to "IPTV").forEach { (key, label) ->
                                TvDropdownMenuItem(text = { Text(label) }, onClick = {
                                    defaultTabMenu = false
                                    container.settingsStore.setDefaultTab(key)
                                    EventBus.emit(BusKeys.TAB_CHANGED)
                                    Toast.makeText(context, "已切换默认模块", Toast.LENGTH_SHORT).show()
                                    if (tvMode) runCatching { defaultTabButtonRequester.requestFocus() }
                                })
                            }
                        }
                    }
                }
            }

            SectionTitle("IPTV")
            SettingCard {
                SettingRow("播放列表源", settings.iptvUrl.ifEmpty { "未设置" }, tvMode) { openSheet("iptv") }
                Divider()
                SettingRow("EPG 地址", settings.epgUrl.ifEmpty { "未设置" }, tvMode) { openSheet("epg") }
                Text(
                    "支持 m3u / m3u8 / txt 播放列表；EPG（XMLTV）用于补充频道台标。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            SectionTitle("存储")
            SettingCard {
                val shape = RoundedCornerShape(12.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().tvRowFocus(shape).clickable { onOpenCache() }.padding(vertical = 14.dp)
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("缓存", style = MaterialTheme.typography.bodyLarge)
                        Text("${cacheStats.fileCount} 个文件 · ${Fmt.size(cacheStats.totalBytes)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }
            }

            SectionTitle("关于")
            SettingCard {
                val shape = RoundedCornerShape(12.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().tvRowFocus(shape).clickable { showLicense = true }.padding(vertical = 14.dp)
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("番茄TV", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("版本 ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }
                Text(
                    "Android 原生实现的本地与网络文件管理器，播放核心为 mpv（libmpv）。开源许可：GPL-3.0-or-later。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (sheetMode != "none") {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { closeSheet() }, sheetState = sheetState) {
            when (sheetMode) {
                "pairing" -> Column(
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
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        TvOutlinedButton(onClick = { sheetMode = "iptv"; stopPairing() }, modifier = Modifier.weight(1f)) { Text("返回手动输入") }
                        TvButton(onClick = { closeSheet() }, modifier = Modifier.weight(1f)) { Text("关闭") }
                    }
                }
                else -> Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(if (sheetMode == "iptv") "IPTV 播放列表" else "EPG 地址", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = draftUrl,
                        onValueChange = { draftUrl = it },
                        placeholder = {
                            Text(if (sheetMode == "iptv") "https://example.com/playlist.m3u" else "https://example.com/epg.xml")
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        if (sheetMode == "iptv") "保存后 IPTV 页面会重新拉取并解析频道。"
                        else "用于解析 XMLTV 频道台标，播放列表自带台标时优先使用列表内台标。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (sheetMode == "iptv" && wide) {
                        TvOutlinedButton(onClick = { openPairing() }, modifier = Modifier.fillMaxWidth()) { Text("手机扫码填写") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        TvOutlinedButton(onClick = { closeSheet() }, modifier = Modifier.weight(1f)) { Text("取消") }
                        TvButton(onClick = { saveSheet() }, modifier = Modifier.weight(1f)) {
                            Text(if (sheetMode == "iptv") "保存并解析" else "保存")
                        }
                    }
                }
            }
        }
    }

    if (showLicense) {
        AlertDialog(
            onDismissRequest = { showLicense = false },
            title = { Text("开源许可") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("番茄TV Android 版基于 GPL-3.0-or-later 发布（因 libmpv 二进制为 GPL-3.0-or-later）。")
                    Text("主要组件：libmpv / mpv / FFmpeg / libass（GPL）、smbj（Apache-2.0）、Apache Commons Net（Apache-2.0）、NanoHTTPD（BSD-3-Clause）、ZXing（Apache-2.0）、OkHttp（Apache-2.0）、Coil（Apache-2.0）、AndroidX / Jetpack Compose / Material 3（Apache-2.0）。")
                    Text("离线文档预览：pdf.js（Apache-2.0）、docx-preview（Apache-2.0）、JSZip（MIT）、SheetJS（Apache-2.0）、pptx-preview（MIT）。")
                }
            },
            confirmButton = { TvTextButton(onClick = { showLicense = false }) { Text("关闭") } }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp, start = 4.dp)
    )
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { content() }
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SettingRow(title: String, value: String, tvMode: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .focusRing(shape, tvMode, MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick).padding(vertical = 14.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

/**
 * 整行可聚焦的开关行：TV 上整行获得焦点环、确认键切换；内部 Switch 不再单独占焦点
 * （否则遥控器要瞄准很小的开关，且整行点击区域无焦点反馈）。
 */
@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().tvRowFocus(shape).clickable { onChange(!checked) }.padding(vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.focusProperties { canFocus = false }
        )
    }
}

/**
 * 滑块行：拖动与遥控器左右键都只更新本地草稿值，松手/按键调整结束时才落盘，
 * 避免每移动一格就写 SharedPreferences 并触发整页重组。
 */
@Composable
private fun SliderRow(title: String, valueLabel: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    var draft by remember(value) { mutableStateOf(value) }
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                if (draft == 0) "不记录" else "$draft 条",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TvSlider(
            value = draft.toFloat(),
            onValueChange = { draft = it.toInt().coerceIn(min, max) },
            valueRange = min.toFloat()..max.toFloat(),
            step = 1f,
            onValueChangeFinished = { if (draft != value) onChange(draft) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun tabLabel(tab: String): String = when (tab) {
    "stream" -> "流媒体"
    "iptv" -> "IPTV"
    else -> "存储库"
}
