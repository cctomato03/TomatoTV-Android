package com.cctomato.tv.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.data.cache.CacheStats
import com.cctomato.tv.data.cache.SourceCacheStat
import com.cctomato.tv.ui.components.PageHeader
import com.cctomato.tv.ui.components.pageRoot
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.ImageMemoryCache
import com.cctomato.tv.util.ThumbnailService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 缓存管理页（对齐鸿蒙 CachePage + SettingsPage 缓存弹层：统计、按来源清理、清理全部、刷新） */
@Composable
fun CacheScreen(onBack: () -> Unit) {
    val container = AppContainer.get()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvMode = com.cctomato.tv.ui.components.LocalTvFocus.current
    val refreshRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var stats by remember { mutableStateOf(CacheStats()) }
    var sources by remember { mutableStateOf<List<SourceCacheStat>>(emptyList()) }
    var confirmClear by remember { mutableStateOf(false) }

    suspend fun reload() {
        val result = withContext(Dispatchers.IO) {
            container.cache.stats() to container.cache.statsBySource()
        }
        stats = result.first
        sources = result.second
    }

    fun sourceName(id: String): String =
        container.sources().firstOrNull { it.id == id }?.name ?: "已删除的存储"

    LaunchedEffect(Unit) { reload() }

    Column(
        modifier = Modifier.pageRoot(
            enabled = tvMode,
            overlayOpen = confirmClear,
            contentKey = listOf(sources.size, confirmClear),
            requesters = arrayOf(refreshRequester)
        )
    ) {
        PageHeader(title = "缓存管理", onBack = onBack)
        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${stats.fileCount}", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("个缓存文件", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.size(stats.totalBytes), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        Text("总占用", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                com.cctomato.tv.ui.components.TvOutlinedButton(
                    onClick = { scope.launch { reload() } },
                    modifier = Modifier.weight(1f).height(48.dp).focusRequester(refreshRequester),
                    shape = RoundedCornerShape(24.dp)
                ) { Text("刷新") }
                com.cctomato.tv.ui.components.TvButton(
                    onClick = { confirmClear = true },
                    enabled = stats.fileCount > 0,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(24.dp)
                ) { Text("清理全部") }
            }
            if (sources.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sources, key = { it.sourceId }) { stat ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sourceName(stat.sourceId), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                                    Text("${stat.fileCount} 个文件 · ${Fmt.size(stat.totalBytes)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                com.cctomato.tv.ui.components.TvTextButton(onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { container.cache.clearSource(stat.sourceId) }
                                        Toast.makeText(context, "已清理该存储的缓存", Toast.LENGTH_SHORT).show()
                                        reload()
                                    }
                                }) { Text("清理") }
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(4.dp))
            }
            Text(
                "缓存只写入应用私有目录，清理后远程文件会在下次打开时重新加载。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清理缓存") },
            text = { Text("确定清理全部 ${stats.fileCount} 个缓存文件（${Fmt.size(stats.totalBytes)}）？不会影响存储来源配置。") },
            confirmButton = {
                com.cctomato.tv.ui.components.TvTextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        withContext(Dispatchers.IO) { container.cache.clearAll() }
                        ImageMemoryCache.clearAll()
                        ThumbnailService.clear()
                        Toast.makeText(context, "缓存已清理", Toast.LENGTH_SHORT).show()
                        reload()
                    }
                }) { Text("清理", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = { com.cctomato.tv.ui.components.TvTextButton(onClick = { confirmClear = false }) { Text("取消") } }
        )
    }
}
