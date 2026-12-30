package com.cctomato.tv.ui.preview

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.ui.components.EmptyState
import com.cctomato.tv.ui.components.LoadingState
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.util.Encoding
import com.cctomato.tv.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 文本预览上限（对齐鸿蒙 TextPreviewPage：4MB / 4000 行） */
private const val MAX_TEXT_BYTES = 4 * 1024 * 1024
private const val MAX_RENDER_LINES = 4000

/** 文本预览（对齐鸿蒙 TextPreviewPage：4MB/4000 行上限、编码探测、等宽字体） */
@Composable
fun TextPreviewScreen(
    sourceId: String,
    path: String,
    name: String,
    size: Long,
    onBack: () -> Unit
) {
    val container = AppContainer.get()
    val tvMode = com.cctomato.tv.ui.components.LocalTvFocus.current
    val scrollState = rememberScrollState()
    val contentRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var loading by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    var encoding by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var truncatedByBytes by remember { mutableStateOf(false) }
    var truncatedByLines by remember { mutableStateOf(false) }

    LaunchedEffect(sourceId, path) {
        loading = true
        error = null
        try {
            val src = container.findSource(sourceId) ?: throw IllegalStateException("来源不存在")
            val result = withContext(Dispatchers.IO) {
                val bytes = container.repository.readRange(src, path, 0, MAX_TEXT_BYTES)
                val decoded = Encoding.decode(bytes)
                val total = if (size > 0) size else bytes.size.toLong()
                Triple(decoded, bytes.size.toLong() < total, bytes.size)
            }
            val lines = result.first.text.split('\n')
            truncatedByLines = lines.size > MAX_RENDER_LINES
            text = if (truncatedByLines) lines.take(MAX_RENDER_LINES).joinToString("\n") else result.first.text
            encoding = result.first.encoding
            truncatedByBytes = result.second
            if (result.third == 0) error = "文件为空"
        } catch (e: Exception) {
            error = e.message?.takeIf { it.isNotBlank() } ?: "读取文件失败"
        } finally {
            loading = false
        }
    }

    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            contentKey = listOf(loading, text.length, error),
            requesters = arrayOf(contentRequester)
        )
    ) {
        PageHeader(title = "文本预览", subtitle = name, onBack = onBack)
        when {
            loading -> LoadingState("正在读取文件…")
            error != null -> EmptyState(title = error ?: "读取失败", modifier = Modifier.weight(1f))
            else -> Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "${Fmt.size(size)}${if (encoding.isNotEmpty()) " · $encoding" else ""}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (truncatedByBytes || truncatedByLines) {
                    Text(
                        if (truncatedByBytes) "文件较大，仅显示前 4MB 内容" else "文件较大，仅显示前 4000 行",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                SelectionContainer(modifier = Modifier.weight(1f)) {
                    Text(
                        text = text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(contentRequester)
                            .onKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                                when (event.key) {
                                    Key.DirectionDown -> {
                                        scope.launch { scrollState.animateScrollBy(160f) }; true
                                    }
                                    Key.DirectionUp -> {
                                        scope.launch { scrollState.animateScrollBy(-160f) }; true
                                    }
                                    Key.PageDown -> {
                                        scope.launch { scrollState.animateScrollBy(800f) }; true
                                    }
                                    Key.PageUp -> {
                                        scope.launch { scrollState.animateScrollBy(-800f) }; true
                                    }
                                    else -> false
                                }
                            }
                            .focusable()
                            .verticalScroll(scrollState)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}
