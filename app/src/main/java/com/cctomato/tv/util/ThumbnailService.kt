package com.cctomato.tv.util

import android.graphics.Bitmap
import android.util.LruCache
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.data.fs.FileSystemClient
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.model.SourceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * 目录缩略图服务（对齐鸿蒙 ThumbnailService.ets）：
 * - 内存 LRU（上限 60 张，key=sourceId|path）；
 * - 解码尺寸 192px，避免原图进内存；
 * - 并发上限 2，inflight 去重；
 * - 跳过 > 24MB 的源文件，避免拖慢列表。
 */
object ThumbnailService {
    private const val THUMB_EDGE = 192
    private const val CACHE_LIMIT = 60
    private const val MAX_SOURCE_BYTES = 24L * 1024 * 1024

    private val cache = object : LruCache<String, Bitmap>(CACHE_LIMIT) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }
    private val inflight = ConcurrentHashMap<String, Boolean>()
    private val semaphore = Semaphore(2)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun keyOf(sourceId: String, path: String): String = "$sourceId|$path"

    fun cached(sourceId: String, path: String): Bitmap? = cache.get(keyOf(sourceId, path))

    /** 异步取缩略图；命中缓存直接回调，否则排队解码 */
    fun request(source: FileSource, entry: FileEntry, onReady: (Bitmap?) -> Unit) {
        if (entry.isDirectory || entry.kind != PreviewKind.IMAGE) {
            onReady(null)
            return
        }
        if (entry.size > MAX_SOURCE_BYTES) {
            onReady(null)
            return
        }
        val key = keyOf(source.id, entry.path)
        cache.get(key)?.let {
            onReady(it)
            return
        }
        if (inflight.putIfAbsent(key, true) != null) {
            return
        }
        scope.launch {
            try {
                val bitmap = semaphore.withPermit { decode(source, entry) }
                if (bitmap != null) cache.put(key, bitmap)
                withContextMain { onReady(bitmap) }
            } catch (err: Exception) {
                Logger.warn("ThumbnailService", "缩略图加载失败: ${err.message}")
                withContextMain { onReady(null) }
            } finally {
                inflight.remove(key)
            }
        }
    }

    private suspend fun withContextMain(block: () -> Unit) {
        kotlinx.coroutines.withContext(Dispatchers.Main) { block() }
    }

    private suspend fun decode(source: FileSource, entry: FileEntry): Bitmap? {
        val container = AppContainer.get()
        return try {
            if (source.type == SourceType.LOCAL) {
                val localPath = container.repository.localContentUri(source, entry.path)
                if (localPath.isNotEmpty()) {
                    ImageDecoder.decode(localPath, THUMB_EDGE)?.let { return it }
                }
                // file:// 来源：物化返回真实路径
                val path = container.repository.materializeToPath(source, entry)
                ImageDecoder.decode(path, THUMB_EDGE)
            } else {
                val local = container.repository.materializeToPath(source, entry)
                ImageDecoder.decode(local, THUMB_EDGE)
            }
        } catch (err: Exception) {
            Logger.warn("ThumbnailService", "解码缩略图失败: ${err.message}")
            null
        }
    }

    fun clear() {
        cache.evictAll()
        inflight.clear()
    }
}
