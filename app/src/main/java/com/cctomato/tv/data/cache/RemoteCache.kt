package com.cctomato.tv.data.cache

import com.cctomato.tv.data.fs.FileSystemClient
import com.cctomato.tv.data.fs.FsError
import com.cctomato.tv.data.fs.FsErrorKind
import com.cctomato.tv.util.Logger
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class CacheEntryMeta(
    val sourceId: String = "",
    val path: String = "",
    val size: Long = 0,
    val complete: Boolean = false,
    val updatedAt: Long = 0
)

data class CacheStats(val fileCount: Int = 0, val totalBytes: Long = 0)

data class SourceCacheStat(val sourceId: String = "", val fileCount: Int = 0, val totalBytes: Long = 0)

private data class IndexRecord(
    val key: String = "",
    val sourceId: String = "",
    val path: String = "",
    val size: Long = 0,
    val updatedAt: Long = 0
)

/**
 * 远程缓存（对齐鸿蒙 RemoteCache.ets）：
 * 目录结构 cacheDir/remote/<sourceId>/<sha256(path)>/data + meta.json，索引 cacheDir/remote/index.json。
 * 只写应用私有缓存目录；LRU 清理；并发下载去重；完整性校验。
 */
class RemoteCache(cacheDir: File) {
    private val root = File(cacheDir, "remote")
    private val gson = Gson()
    private val index = ArrayList<IndexRecord>()
    private val inflight = HashMap<String, kotlinx.coroutines.sync.Mutex>()

    init {
        root.mkdirs()
        loadIndex()
    }

    private fun indexFile() = File(root, "index.json")

    private fun loadIndex() {
        index.clear()
        try {
            val file = indexFile()
            if (!file.exists()) return
            val text = file.readText()
            if (text.isEmpty()) return
            val parsed: List<IndexRecord> = gson.fromJson(text, object : TypeToken<List<IndexRecord>>() {}.type)
            index.addAll(parsed)
        } catch (err: Exception) {
            Logger.warn("RemoteCache", "读取缓存索引失败")
            index.clear()
        }
    }

    @Synchronized
    private fun saveIndex() {
        try {
            indexFile().writeText(gson.toJson(index))
        } catch (err: Exception) {
            Logger.error("RemoteCache", "写入缓存索引失败", err)
        }
    }

    private fun keyOf(path: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun entryDir(sourceId: String, key: String) = File(File(root, sourceId), key)

    fun dataPath(sourceId: String, key: String): File = File(entryDir(sourceId, key), "data")

    /** 命中且完整的缓存文件路径；未命中返回空串 */
    fun find(sourceId: String, path: String): String {
        val key = keyOf(path)
        val data = dataPath(sourceId, key)
        try {
            if (!data.exists()) return ""
            val metaFile = File(entryDir(sourceId, key), "meta.json")
            var expectedSize = 0L
            if (metaFile.exists()) {
                val meta = gson.fromJson(metaFile.readText(), CacheEntryMeta::class.java)
                if (meta == null || !meta.complete) return ""
                expectedSize = meta.size
            }
            val actualSize = data.length()
            if (actualSize == 0L || (expectedSize > 0 && actualSize != expectedSize)) {
                Logger.warn("RemoteCache", "缓存条目不完整，重新下载 size=$actualSize/$expectedSize")
                discard(sourceId, path)
                return ""
            }
            touch(key)
            return data.absolutePath
        } catch (err: Exception) {
            return ""
        }
    }

    /** 下载并物化到本地缓存文件，返回本地路径（同一 source+path 并发调用会等待首个下载完成） */
    suspend fun download(client: FileSystemClient, sourceId: String, path: String, expectedSize: Long): String =
        withContext(Dispatchers.IO) {
            find(sourceId, path).let { if (it.isNotEmpty()) return@withContext it }
            val lockKey = "$sourceId|$path"
            val mutex = synchronized(inflight) { inflight.getOrPut(lockKey) { kotlinx.coroutines.sync.Mutex() } }
            mutex.lock()
            try {
                find(sourceId, path).let { if (it.isNotEmpty()) return@withContext it }
                downloadLocked(client, sourceId, path, expectedSize)
            } finally {
                mutex.unlock()
            }
        }

    private suspend fun downloadLocked(
        client: FileSystemClient, sourceId: String, path: String, expectedSize: Long
    ): String {
        val key = keyOf(path)
        val dir = entryDir(sourceId, key)
        dir.mkdirs()
        val data = File(dir, "data")
        var total = 0L
        var failure: Throwable? = null
        data.outputStream().use { out ->
            var position = 0L
            val chunk = 512 * 1024
            while (true) {
                val want = if (expectedSize > 0) minOf(chunk.toLong(), expectedSize - position).toInt() else chunk
                if (want <= 0) break
                val bytes = try {
                    client.readRange(path, position, want)
                } catch (err: Throwable) {
                    failure = err
                    break
                }
                if (bytes.isEmpty()) break
                out.write(bytes)
                total += bytes.size
                position += bytes.size
                if (expectedSize > 0 && total >= expectedSize) break
            }
        }
        if (failure != null) {
            data.delete()
            throw FsError(FsErrorKind.CACHE, failure?.message ?: "缓存读写失败")
        }
        if (total == 0L || (expectedSize > 0 && total != expectedSize)) {
            data.delete()
            throw FsError(FsErrorKind.CACHE, "缓存读写失败")
        }
        val meta = CacheEntryMeta(sourceId, path, total, true, System.currentTimeMillis())
        File(dir, "meta.json").writeText(gson.toJson(meta))
        upsert(key, sourceId, path, total)
        saveIndex()
        return data.absolutePath
    }

    @Synchronized
    private fun upsert(key: String, sourceId: String, path: String, size: Long) {
        val i = index.indexOfFirst { it.key == key }
        val record = IndexRecord(key, sourceId, path, size, System.currentTimeMillis())
        if (i >= 0) index[i] = record else index.add(record)
    }

    @Synchronized
    private fun touch(key: String) {
        val i = index.indexOfFirst { it.key == key }
        if (i >= 0) index[i] = index[i].copy(updatedAt = System.currentTimeMillis())
    }

    private fun sizeOf(sourceId: String, key: String): Long {
        val f = dataPath(sourceId, key)
        return if (f.exists()) f.length() else 0L
    }

    /** 统计缓存文件数与总大小 */
    @Synchronized
    fun stats(): CacheStats {
        var count = 0
        var bytes = 0L
        for (item in index) {
            val size = sizeOf(item.sourceId, item.key)
            if (size > 0) {
                count++
                bytes += size
            }
        }
        return CacheStats(count, bytes)
    }

    /** 按来源统计缓存占用 */
    @Synchronized
    fun statsBySource(): List<SourceCacheStat> {
        val groups = HashMap<String, SourceCacheStat>()
        for (item in index) {
            val size = sizeOf(item.sourceId, item.key)
            if (size <= 0) continue
            val existing = groups[item.sourceId]
            groups[item.sourceId] = if (existing == null) {
                SourceCacheStat(item.sourceId, 1, size)
            } else {
                existing.copy(fileCount = existing.fileCount + 1, totalBytes = existing.totalBytes + size)
            }
        }
        return groups.values.sortedByDescending { it.totalBytes }
    }

    private fun removeEntry(item: IndexRecord) {
        try {
            entryDir(item.sourceId, item.key).deleteRecursively()
        } catch (_: Exception) {
        }
    }

    /** 只清理某个来源的缓存 */
    @Synchronized
    fun clearSource(sourceId: String) {
        val survivors = ArrayList<IndexRecord>()
        for (item in index) {
            if (item.sourceId == sourceId) removeEntry(item) else survivors.add(item)
        }
        index.clear()
        index.addAll(survivors)
        saveIndex()
        try {
            File(root, sourceId).deleteRecursively()
        } catch (_: Exception) {
        }
    }

    /** 清理全部缓存（不影响来源配置） */
    @Synchronized
    fun clearAll() {
        try {
            root.deleteRecursively()
        } catch (err: Exception) {
            Logger.warn("RemoteCache", "删除缓存目录失败")
        }
        index.clear()
        root.mkdirs()
        saveIndex()
    }

    /** 按上限做 LRU 清理 */
    @Synchronized
    fun pruneToLimit(limitMb: Int) {
        val limitBytes = limitMb.toLong() * 1024 * 1024
        val ordered = index.sortedBy { it.updatedAt }
        var total = ordered.sumOf { sizeOf(it.sourceId, it.key) }
        val survivors = ArrayList<IndexRecord>()
        for (item in ordered) {
            if (total > limitBytes) {
                total -= sizeOf(item.sourceId, item.key)
                removeEntry(item)
            } else {
                survivors.add(item)
            }
        }
        index.clear()
        index.addAll(survivors)
        saveIndex()
    }

    @Synchronized
    private fun discard(sourceId: String, path: String) {
        val key = keyOf(path)
        val i = index.indexOfFirst { it.key == key && it.sourceId == sourceId }
        if (i >= 0) {
            removeEntry(index[i])
            index.removeAt(i)
            saveIndex()
        }
    }
}
