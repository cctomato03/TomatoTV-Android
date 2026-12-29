package com.cctomato.tv.util

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * 图片像素内存缓存（对齐鸿蒙 ImageMemoryCache.ets）：
 * - LRU 6 张，key=sourceId|path；
 * - 同一路径并发请求去重（inflight 共享同一个结果，调用方挂起等待）；
 * - 退出查看器不清空，重开同一张图不再重新解码/请求。
 */
object ImageMemoryCache {
    private const val LIMIT = 6

    private val cache = object : LruCache<String, Bitmap>(LIMIT) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }
    private val inflight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    fun keyOf(sourceId: String, path: String): String = "$sourceId|$path"

    fun peek(sourceId: String, path: String): Bitmap? = cache.get(keyOf(sourceId, path))

    fun put(sourceId: String, path: String, bitmap: Bitmap) {
        cache.put(keyOf(sourceId, path), bitmap)
    }

    /** 取或解码；[factory] 可挂起（调用方负责放到 IO 线程）。同一路径并发调用只解码一次 */
    suspend fun ensure(sourceId: String, path: String, factory: suspend () -> Bitmap?): Bitmap? {
        val key = keyOf(sourceId, path)
        cache.get(key)?.let { return it }
        val mine = CompletableDeferred<Bitmap?>()
        val existing = inflight.putIfAbsent(key, mine)
        if (existing != null) {
            return existing.await()
        }
        val decoded = try {
            factory()
        } catch (err: Exception) {
            Logger.warn("ImageMemoryCache", "解码失败: ${err.message}")
            null
        }
        if (decoded != null) cache.put(key, decoded)
        inflight.remove(key, mine)
        mine.complete(decoded)
        return decoded
    }

    fun clearAll() {
        cache.evictAll()
        inflight.clear()
    }
}
