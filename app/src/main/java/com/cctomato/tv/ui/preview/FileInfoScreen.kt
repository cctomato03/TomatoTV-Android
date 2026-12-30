package com.cctomato.tv.ui.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.util.FileOpener
import com.cctomato.tv.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 文件信息页（对齐鸿蒙 FileInfoPage）：名称/路径/大小/类型/修改时间/MIME + 系统打开方式 */
@Composable
fun FileInfoScreen(
    sourceId: String,
    path: String,
    name: String,
    size: Long,
    onBack: () -> Unit
) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvMode = com.cctomato.tv.ui.components.LocalTvFocus.current
    val openRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var lastModified by remember { mutableStateOf(0L) }
    var mime by remember { mutableStateOf(FileKinds.mimeOfKind(FileKinds.kindOf(name), name)) }
    var opening by remember { mutableStateOf(false) }

    LaunchedEffect(sourceId, path) {
        try {
            val src = container.findSource(sourceId)
            if (src != null) {
                val entry = withContext(Dispatchers.IO) { container.repository.stat(src, path) }
                lastModified = entry.lastModified
                if (entry.mimeType.isNotEmpty()) mime = entry.mimeType
            }
        } catch (_: Exception) {
        }
    }

    fun openExternal() {
        if (opening) return
        opening = true
        scope.launch {
            val ok = FileOpener.openWithSystem(
                context, sourceId, path, name, size, FileKinds.kindOf(name), mime
            )
            if (!ok) {
                android.widget.Toast.makeText(context, "没有可以打开该文件的应用", android.widget.Toast.LENGTH_SHORT).show()
            }
            opening = false
        }
    }

    Column(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            contentKey = listOf(lastModified),
            requesters = arrayOf(openRequester)
        )
    ) {
        PageHeader(title = "文件信息", subtitle = name, onBack = onBack)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            InfoRow("名称", name)
            InfoRow("路径", path)
            InfoRow("大小", Fmt.size(size))
            InfoRow("类型", mime)
            InfoRow("修改时间", Fmt.dateTime(lastModified))
            Spacer(Modifier.height(20.dp))
            com.cctomato.tv.ui.components.TvButton(
                onClick = { openExternal() },
                enabled = !opening,
                modifier = Modifier.fillMaxWidth().height(48.dp).focusRequester(openRequester),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
            ) { Text(if (opening) "正在准备…" else "用其他应用打开") }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.weight(0.3f))
        Text(value, fontWeight = FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.weight(0.7f))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
