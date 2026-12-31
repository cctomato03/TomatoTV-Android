package com.cctomato.tv.ui.source

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.data.fs.FsError
import com.cctomato.tv.data.fs.FsErrorKind
import com.cctomato.tv.data.fs.FsErrorText
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.model.SourceFactory
import com.cctomato.tv.model.SourceType
import com.cctomato.tv.server.PairingForm
import com.cctomato.tv.server.PairingServer
import com.cctomato.tv.ui.Breakpoint
import com.cctomato.tv.ui.Layout
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.util.CustomHeaders
import com.cctomato.tv.util.QrCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 添加/编辑存储（对齐鸿蒙 SourceEditPage：动态表单、校验、测试连接、保存、删除、扫码填写） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceEditScreen(
    sourceId: String,
    initialType: SourceType,
    isNew: Boolean,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    breakpoint: Breakpoint
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val existing: FileSource? = remember(sourceId) { if (isNew) null else container.findSource(sourceId) }
    val savedPassword = remember(sourceId) { existing?.let { container.sourceStore.passwordOf(it) } ?: "" }

    var type by remember { mutableStateOf(existing?.type ?: initialType) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var url by remember { mutableStateOf(existing?.url ?: "") }
    var host by remember { mutableStateOf(existing?.host ?: "") }
    var portText by remember { mutableStateOf((existing?.port ?: SourceFactory.defaultPort(existing?.type ?: initialType)).toString().takeIf { it != "0" } ?: "") }
    var share by remember { mutableStateOf(existing?.share ?: "") }
    var rootPath by remember { mutableStateOf(existing?.rootPath ?: "") }
    var domain by remember { mutableStateOf(existing?.domain ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember { mutableStateOf(savedPassword) }
    var localUri by remember { mutableStateOf(existing?.localUri ?: "") }
    var secure by remember { mutableStateOf(existing?.secure ?: false) }
    var customHeaders by remember { mutableStateOf(existing?.customHeaders ?: "") }
    var showPassword by remember { mutableStateOf(false) }

    var nameError by remember { mutableStateOf("") }
    var addressError by remember { mutableStateOf("") }
    var hostError by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf("") }
    var customHeadersError by remember { mutableStateOf("") }

    var testing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // 扫码填写
    var pairingVisible by remember { mutableStateOf(false) }
    var pairingUrl by remember { mutableStateOf("") }
    var pairingError by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pairingServer by remember { mutableStateOf<PairingServer?>(null) }

    val dirPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            localUri = uri.toString()
            localError = ""
        }
    }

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

    fun startPairing() {
        pairingError = ""
        qrBitmap = null
        pairingUrl = ""
        pairingVisible = true
        val server = PairingServer(
            handler = { form: PairingForm ->
                scope.launch {
                    val parsed = runCatching { SourceType.valueOf(form.type) }.getOrDefault(SourceType.WEBDAV)
                    type = parsed
                    name = form.name
                    url = form.url
                    host = form.host
                    portText = form.port.ifEmpty { SourceFactory.defaultPort(parsed).toString().takeIf { it != "0" } ?: "" }
                    share = form.share
                    rootPath = form.rootPath
                    domain = form.domain
                    username = form.username
                    password = form.password
                    secure = form.secure == "true"
                    if (form.localPath.isNotEmpty()) localUri = form.localPath
                    nameError = ""; addressError = ""; hostError = ""; localError = ""
                }
            },
            onSubmitted = {
                scope.launch {
                    android.widget.Toast.makeText(context, "已收到手机提交，请核对后保存", android.widget.Toast.LENGTH_SHORT).show()
                    kotlinx.coroutines.delay(400)
                    stopPairing()
                }
            }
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

    fun buildSource(): FileSource {
        val base = existing?.copy() ?: SourceFactory.blank(type).copy(id = SourceFactory.newId())
        val port = portText.toIntOrNull() ?: SourceFactory.defaultPort(type)
        return base.copy(
            type = type, name = name.trim(), url = url.trim(), host = host.trim(), port = port,
            share = share.trim(), rootPath = rootPath.trim(), domain = domain.trim(),
            username = username.trim(), password = password, localUri = localUri, secure = secure,
            customHeaders = customHeaders.trim()
        )
    }

    fun validate(): Boolean {
        nameError = ""
        addressError = ""
        hostError = ""
        localError = ""
        customHeadersError = ""
        var ok = true
        if (name.trim().isEmpty()) { nameError = "请输入名称"; ok = false }
        when (type) {
            SourceType.WEBDAV -> {
                val u = url.trim()
                if (u.isEmpty()) { addressError = "请输入服务器地址"; ok = false }
                else if (!u.startsWith("http://") && !u.startsWith("https://")) { addressError = "地址需以 http:// 或 https:// 开头"; ok = false }
            }
            SourceType.SMB, SourceType.FTP -> {
                if (host.trim().isEmpty()) { hostError = "请输入服务器地址"; ok = false }
                if (type == SourceType.SMB && share.trim().isEmpty()) { hostError = "请输入共享名"; ok = false }
                val port = portText.toIntOrNull()
                if (port == null || port !in 1..65535) { hostError = "端口需为 1-65535"; ok = false }
            }
            SourceType.LOCAL -> {
                if (localUri.isEmpty()) { localError = "请选择目录"; ok = false }
            }
        }
        CustomHeaders.validate(customHeaders)?.let {
            customHeadersError = it
            ok = false
        }
        return ok
    }

    fun testConnection() {
        if (!validate()) return
        testing = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { container.repository.test(buildSource()) }
                android.widget.Toast.makeText(context, "连接成功", android.widget.Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
                val fe = e as? FsError
                val msg = when (fe?.kind) {
                    FsErrorKind.AUTH -> FsErrorText.AUTH
                    FsErrorKind.PERMISSION -> FsErrorText.PERMISSION
                    FsErrorKind.TIMEOUT -> FsErrorText.TIMEOUT
                    FsErrorKind.NOT_FOUND -> FsErrorText.NOT_FOUND
                    else -> FsErrorText.NETWORK
                }
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
            } finally {
                testing = false
            }
        }
    }

    fun save() {
        if (!validate()) return
        saving = true
        scope.launch {
            try {
                val src = buildSource()
                withContext(Dispatchers.IO) {
                    container.sourceStore.save(src)
                    container.invalidateSource(src.id)
                }
                saving = false
                onSaved()
            } catch (e: Exception) {
                saving = false
                android.widget.Toast.makeText(context, "保存失败，请稍后重试", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    val tvMode = com.cctomato.tv.ui.components.LocalTvFocus.current
    val firstChipRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            overlayOpen = pairingVisible || confirmDelete,
            contentKey = listOf(type, pairingVisible, confirmDelete),
            requesters = arrayOf(firstChipRequester)
        )
    ) {
        PageHeader(title = if (isNew) "添加存储" else "编辑存储", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("类型", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceFactory.allTypes().forEachIndexed { index, item ->
                    com.cctomato.tv.ui.components.TvFilterChip(
                        selected = type == item,
                        onClick = {
                            type = item
                            if (portText.isEmpty() || portText == "0") {
                                val p = SourceFactory.defaultPort(item)
                                portText = if (p > 0) p.toString() else ""
                            }
                        },
                        label = { Text(SourceFactory.typeLabel(item)) },
                        modifier = if (index == 0) Modifier.focusRequester(firstChipRequester) else Modifier
                    )
                }
            }

            FormField("名称", "例如：家里的 NAS", name, { name = it }, nameError)

            when (type) {
                SourceType.WEBDAV -> FormField("服务器地址", "https://example.com/dav", url, { url = it }, addressError)
                SourceType.SMB, SourceType.FTP -> {
                    FormField("服务器地址", "主机名或 IP", host, { host = it }, hostError)
                    FormField("端口", SourceFactory.defaultPort(type).toString(), portText, { portText = it.filter { c -> c.isDigit() } }, "", KeyboardType.Number)
                }
                SourceType.LOCAL -> {
                    com.cctomato.tv.ui.components.TvOutlinedButton(
                        onClick = { dirPicker.launch(null) },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (localUri.isEmpty()) "选择目录" else "已选择：${Uri.decode(localUri).substringAfterLast("/").substringAfterLast(":")}")
                    }
                    if (localError.isNotEmpty()) FieldError(localError)
                    if (localUri.isNotEmpty()) {
                        Text(localUri, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        "Android 通过系统目录选择器授权访问本机目录，重启后仍可访问；授权失效时可回到本页重新选择。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (type == SourceType.SMB) {
                FormField("共享名", "share", share, { share = it }, "")
                FormField("根路径", "可留空", rootPath, { rootPath = it }, "")
                FormField("域", "可留空", domain, { domain = it }, "")
            }
            if (type == SourceType.FTP) {
                FormField("根路径", "可留空", rootPath, { rootPath = it }, "")
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("使用 FTPS（TLS）", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "端口 990 走隐式 TLS，端口 21 走显式 AUTH TLS。",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = secure,
                        onCheckedChange = { on ->
                            secure = on
                            val current = portText.toIntOrNull()
                            if (on && (current == 21 || current == null)) portText = "990"
                            else if (!on && current == 990) portText = "21"
                        },
                        modifier = Modifier.focusRing(CircleShape, tvMode, MaterialTheme.colorScheme.primary)
                    )
                }
            }

            if (type != SourceType.LOCAL) {
                FormField("用户名", "可留空", username, { username = it }, "")
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    placeholder = { Text("可留空") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPassword) "隐藏密码" else "显示密码"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().focusRing(
                        RoundedCornerShape(14.dp),
                        tvMode,
                        MaterialTheme.colorScheme.primary
                    )
                )
            }

            Column {
                OutlinedTextField(
                    value = customHeaders,
                    onValueChange = {
                        customHeaders = it
                        customHeadersError = ""
                    },
                    label = { Text("自定义 Header") },
                    placeholder = { Text("每行一条，例如：\nUser-Agent: pan.baidu.com") },
                    singleLine = false,
                    minLines = 2,
                    maxLines = 6,
                    isError = customHeadersError.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().focusRing(
                        RoundedCornerShape(14.dp),
                        tvMode,
                        MaterialTheme.colorScheme.primary
                    )
                )
                if (customHeadersError.isNotEmpty()) FieldError(customHeadersError)
                Text(
                    "仅 WebDAV 的 HTTP 请求会携带；每行格式为 名称: 值。Range、Depth 及已填用户名密码时的 Authorization 不会被覆盖。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (Layout.isWide(breakpoint) && isNew) {
                com.cctomato.tv.ui.components.TvOutlinedButton(
                    onClick = { startPairing() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp)
                ) { Text("手机扫码填写参数") }
                Text(
                    "在智慧屏上打开二维码，用手机浏览器填写后自动回显到本页；关闭二维码后链接立即失效。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                com.cctomato.tv.ui.components.TvOutlinedButton(
                    onClick = { testConnection() },
                    enabled = !testing,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(24.dp)
                ) { Text(if (testing) "测试中…" else "测试连接") }
                com.cctomato.tv.ui.components.TvButton(
                    onClick = { save() },
                    enabled = !saving,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(24.dp)
                ) { Text(if (saving) "保存中…" else "保存") }
            }

            if (!isNew) {
                com.cctomato.tv.ui.components.TvTextButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("删除此存储", color = MaterialTheme.colorScheme.primary) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除存储") },
            text = { Text("确定删除「${existing.name}」？该操作不会删除远端文件。") },
            confirmButton = {
                com.cctomato.tv.ui.components.TvTextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        container.sourceStore.remove(existing.id)
                        container.invalidateSource(existing.id)
                        onSaved()
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = { com.cctomato.tv.ui.components.TvTextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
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
                    androidx.compose.foundation.Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "二维码",
                        modifier = Modifier.size(260.dp)
                    )
                } else if (pairingError.isEmpty()) {
                    androidx.compose.material3.CircularProgressIndicator()
                }
                if (pairingError.isNotEmpty()) {
                    Text(pairingError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
                if (pairingUrl.isNotEmpty()) {
                    Text(pairingUrl, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    "手机与大屏需在同一局域网；提交后本链接立即失效，关闭此窗口会停止服务。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                com.cctomato.tv.ui.components.TvOutlinedButton(onClick = { stopPairing() }) { Text("关闭") }
            }
        }
    }
}

@Composable
private fun FormField(
    label: String,
    placeholder: String,
    value: String,
    onChange: (String) -> Unit,
    error: String,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    Column {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            singleLine = true,
            isError = error.isNotEmpty(),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().focusRing(
                RoundedCornerShape(14.dp),
                com.cctomato.tv.ui.components.LocalTvFocus.current,
                MaterialTheme.colorScheme.primary
            )
        )
        if (error.isNotEmpty()) FieldError(error)
    }
}

@Composable
private fun FieldError(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
}
