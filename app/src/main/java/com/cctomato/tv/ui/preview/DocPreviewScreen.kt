package com.cctomato.tv.ui.preview

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.util.FileOpener
import com.cctomato.tv.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

/** 单文件预览上限：超过后只提示用其他应用打开（对齐鸿蒙 MAX_DOC_BYTES） */
private const val MAX_DOC_BYTES = 64L * 1024 * 1024

/**
 * PDF / Office 离线预览（对齐鸿蒙 DocPreviewPage + DocumentWebView）：
 * - 复用 assets/viewer/{pdf,docx,sheet,pptx} 的离线渲染库（pdf.js / docx-preview / SheetJS / pptx-preview）；
 * - WebView 加载 file:///android_asset/viewer/<kind>/index.html；
 * - 文档字节通过 shouldInterceptRequest 注入虚拟同源地址 https://tomato.doc.local/doc，
 *   PDF worker 通过 /worker 注入；其余 http(s) 请求一律 403；
 * - 不注册 JS bridge、不开启 fileAccess / onlineImageAccess / mixedContent。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DocPreviewScreen(
    sourceId: String,
    path: String,
    name: String,
    kind: PreviewKind,
    size: Long,
    onBack: () -> Unit
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvMode = com.cctomato.tv.ui.components.LocalTvFocus.current
    val actionRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val dir = when (kind) {
        PreviewKind.PDF -> "pdf"
        PreviewKind.DOCX -> "docx"
        PreviewKind.XLSX -> "sheet"
        PreviewKind.PPTX -> "pptx"
        else -> "pdf"
    }
    var docBytes by remember { mutableStateOf<ByteArray?>(null) }
    var workerBytes by remember { mutableStateOf<ByteArray?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var renderFailed by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(sourceId, path, dir, reloadTick) {
        error = null
        renderFailed = false
        docBytes = null
        workerBytes = null
        progress = 0
        try {
            if (size > MAX_DOC_BYTES) {
                throw IllegalStateException("文件超过 ${formatSize(MAX_DOC_BYTES)}，请用其他应用打开")
            }
            val result = withContext(Dispatchers.IO) {
                val src = container.findSource(sourceId) ?: throw IllegalStateException("来源不存在")
                val bytes = container.repository.readRange(src, path, 0, MAX_DOC_BYTES.toInt())
                val worker = if (dir == "pdf") {
                    container.appContext.assets.open("viewer/pdf/pdf.worker.min.js").use { it.readBytes() }
                } else null
                bytes to worker
            }
            if (result.first.isEmpty()) throw IllegalStateException("文件为空或无法读取")
            docBytes = result.first
            workerBytes = result.second
        } catch (e: Exception) {
            error = e.message?.takeIf { it.isNotBlank() } ?: "读取文件失败"
        }
    }

    fun openExternal() {
        scope.launch {
            val ok = FileOpener.openWithSystem(
                context, sourceId, path, name, size, kind, FileKinds.mimeOfKind(kind, name)
            )
            if (!ok) {
                android.widget.Toast.makeText(context, "没有可以打开该文件的应用", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            contentKey = listOf(error, renderFailed, docBytes != null),
            requesters = arrayOf(actionRequester)
        )
    ) {
        PageHeader(title = name, subtitle = "${kindLabel(kind)} · 文档预览", onBack = onBack)
        val err = error
        val failed = renderFailed
        if (err != null || failed) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(24.dp))
                Text("无法预览该文档", style = MaterialTheme.typography.titleMedium)
                Text(
                    err ?: "无法渲染该文档，请用其他应用打开",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(8.dp)
                )
                Spacer(Modifier.height(8.dp))
                com.cctomato.tv.ui.components.TvButton(
                    onClick = { openExternal() },
                    modifier = Modifier.padding(8.dp).focusRequester(actionRequester)
                ) { Text("用其他应用打开") }
                com.cctomato.tv.ui.components.TvOutlinedButton(onClick = { reloadTick++ }, modifier = Modifier.padding(8.dp)) { Text("重试应用内预览") }
            }
            return@Column
        }
        val bytes = docBytes
        if (bytes == null) {
            Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("正在准备文档…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            return@Column
        }
        Box(modifier = Modifier.weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        // 离线 viewer 页面及其相对脚本从 file:///android_asset 加载，需要允许文件访问；
                        // 跨源文件访问 / 通用访问保持关闭，网络请求只放行 tomato.doc.local。
                        settings.allowFileAccess = true
                        settings.allowFileAccessFromFileURLs = false
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.allowContentAccess = false
                        // 内嵌 data:/blob: 图片需要 loadsImagesAutomatically=true；网络图片由 blockNetworkImage 拦截
                        settings.blockNetworkImage = true
                        settings.loadsImagesAutomatically = true
                        settings.domStorageEnabled = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.setSupportZoom(true)
                        settings.textZoom = 100
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                val url = request.url?.toString() ?: return null
                                // 本地离线资源（index.html 及其相对脚本）交给 WebView 自己从 assets 加载
                                if (url.startsWith("file:///android_asset/") || url.startsWith("blob:") || url.startsWith("data:")) {
                                    return null
                                }
                                if (!url.startsWith("https://tomato.doc.local/")) {
                                    return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                                }
                                val pathPart = request.url?.path ?: ""
                                val cors = mapOf(
                                    "Access-Control-Allow-Origin" to "*",
                                    "Cache-Control" to "no-store"
                                )
                                return when {
                                    pathPart == "/doc" -> WebResourceResponse(
                                        "application/octet-stream", null, 200, "OK", cors, ByteArrayInputStream(bytes)
                                    )
                                    pathPart == "/worker" -> {
                                        val w = workerBytes ?: ByteArray(0)
                                        WebResourceResponse(
                                            "application/javascript", "utf-8", 200, "OK", cors, ByteArrayInputStream(w)
                                        )
                                    }
                                    else -> WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                progress = 100
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                // 仅主框架错误才视为渲染失败；子资源（如图片）失败不打断预览
                                if (request?.isForMainFrame == true) {
                                    Logger.warn("DocPreview", "WebView 主框架加载失败: ${error?.description}")
                                    renderFailed = true
                                }
                            }
                        }
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                                Logger.debug(
                                    "DocPreview",
                                    "[console] ${consoleMessage?.message()} @${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()}"
                                )
                                return true
                            }
                        }
                        webView = this
                        loadUrl("file:///android_asset/viewer/$dir/index.html")
                    }
                }
            )
            if (progress in 1..99) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
        // 底部：类型/大小 + 用其他应用打开（对齐鸿蒙 DocPreviewPage 底部栏）
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${kindLabel(kind)} · ${formatSize(size)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            com.cctomato.tv.ui.components.TvOutlinedButton(onClick = { openExternal() }) { Text("用其他应用打开") }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                webView?.destroy()
            } catch (_: Exception) {
            }
        }
    }
}

private fun kindLabel(kind: PreviewKind): String = when (kind) {
    PreviewKind.PDF -> "PDF 文档"
    PreviewKind.DOCX -> "Word 文档"
    PreviewKind.XLSX -> "Excel 表格"
    PreviewKind.PPTX -> "PowerPoint 演示"
    else -> "文档"
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.size - 1) {
        value /= 1024
        unit++
    }
    return if (value >= 100 || unit == 0) "${value.toLong()} ${units[unit]}"
    else String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
}
