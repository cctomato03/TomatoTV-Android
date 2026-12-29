package com.cctomato.tv.server

import com.cctomato.tv.data.fs.FileSystemClient
import com.cctomato.tv.util.Logger
import com.cctomato.tv.util.RangeHeader
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * 本机回环只读 HTTP 代理（对齐鸿蒙 MediaStreamServer）：
 * 把任意 FileSystemClient.readRange 暴露成 mpv 可直接播放的 http URL。
 * - 仅监听 127.0.0.1，随机端口，URL 含 20 字符随机 token；
 * - 支持 Range / 206 / 416 / Accept-Ranges；
 * - 单次响应上限 64MB；按 512KB 分块流式发送（NanoHTTPD 的 InputStream 模式）。
 */
class MediaStreamServer private constructor() : NanoHTTPD("127.0.0.1", 0) {

    private data class StreamEntry(
        val token: String,
        val sourceId: String,
        val path: String,
        val size: Long,
        val mimeType: String,
        val client: FileSystemClient
    )

    private val entries = HashMap<String, StreamEntry>()
    private var started = false

    @Synchronized
    private fun ensureStarted(): Int {
        if (started) return listeningPort
        try {
            start(SOCKET_READ_TIMEOUT, false)
            started = true
            Logger.info("MediaStreamServer", "本地流式代理已启动 127.0.0.1:$listeningPort")
        } catch (err: Exception) {
            Logger.warn("MediaStreamServer", "启动流式代理失败: ${err.message}")
        }
        return listeningPort
    }

    /** 注册一个可流式播放的文件，返回播放器 URL（失败返回空串） */
    @Synchronized
    fun register(client: FileSystemClient, sourceId: String, path: String, size: Long, mimeType: String): String {
        val port = ensureStarted()
        if (port <= 0) return ""
        val token = randomToken()
        val entry = StreamEntry(token, sourceId, path, size, mimeType, client)
        entries[token] = entry
        Logger.info("MediaStreamServer", "已注册流式播放: mime=$mimeType size=$size path=$path")
        return "http://127.0.0.1:$port/stream/$token/${java.net.URLEncoder.encode(path, "UTF-8")}"
    }

    /** 释放某来源的全部流条目 */
    @Synchronized
    fun release(sourceId: String) {
        entries.entries.removeAll { it.value.sourceId == sourceId }
    }

    @Synchronized
    fun stopServer() {
        entries.clear()
        if (started) {
            try {
                stop()
            } catch (_: Exception) {
            }
            started = false
        }
    }

    fun isRunning(): Boolean = started

    override fun serve(session: IHTTPSession): Response {
        val method = session.method
        val target = session.uri ?: "/"
        val segments = target.split('/')
        if (segments.size < 4 || segments[1] != "stream") {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not Found")
        }
        val token = segments[2]
        val entry = synchronized(this) { entries[token] }
        if (entry == null) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "Forbidden")
        }
        if (method != Method.GET && method != Method.HEAD) {
            return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, "text/plain", "Method Not Allowed")
        }
        val rangeHeader = session.headers["range"] ?: ""
        val range = RangeHeader.parse(rangeHeader, entry.size)
        Logger.info(
            "MediaStreamServer",
            "播放器请求 $method range=\"${rangeHeader.ifEmpty { "无" }}\" size=${entry.size}"
        )
        if (!range.valid || range.start < 0) {
            val resp = newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "")
            resp.addHeader("Content-Range", "bytes */${entry.size}")
            return resp
        }
        // 单次响应上限 64MB（与鸿蒙版一致），由播放器自行续请求
        val maxSpan = 64L * 1024 * 1024
        var end = range.end
        var partial = range.partial
        if (end - range.start + 1 > maxSpan) {
            end = range.start + maxSpan - 1
            partial = true
        }
        val total = end - range.start + 1
        val status = if (partial) Response.Status.PARTIAL_CONTENT else Response.Status.OK
        val mime = entry.mimeType.ifEmpty { "application/octet-stream" }
        if (method == Method.HEAD) {
            return newFixedLengthResponse(status, mime, "").also {
                it.addHeader("Content-Length", total.toString())
                it.addHeader("Accept-Ranges", "bytes")
                if (partial) it.addHeader("Content-Range", "bytes ${range.start}-$end/${entry.size}")
            }
        }
        // 用管道把分块读取接到 NanoHTTPD 的响应流；客户端断开时写入抛 IOException 结束
        val out = PipedOutputStream()
        val input = PipedInputStream(out, 512 * 1024)
        thread(name = "tomato-stream", isDaemon = true) {
            try {
                var offset = range.start
                while (offset <= end) {
                    val want = minOf(4 * 1024 * 1024L, end - offset + 1).toInt()
                    val bytes = runBlocking { entry.client.readRange(entry.path, offset, want) }
                    if (bytes.isEmpty()) break
                    out.write(bytes)
                    out.flush()
                    offset += bytes.size
                }
            } catch (err: Exception) {
                Logger.warn("MediaStreamServer", "读取/发送媒体数据失败 offset=${range.start}: ${err.message}")
            } finally {
                try {
                    out.close()
                } catch (_: Exception) {
                }
            }
        }
        return newFixedLengthResponse(status, mime, input, total).also {
            it.addHeader("Accept-Ranges", "bytes")
            if (partial) it.addHeader("Content-Range", "bytes ${range.start}-$end/${entry.size}")
            it.addHeader("Cache-Control", "no-store")
        }
    }

    private fun randomToken(): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val random = SecureRandom()
        val sb = StringBuilder()
        repeat(20) { sb.append(alphabet[random.nextInt(alphabet.length)]) }
        return sb.toString()
    }

    companion object {
        private val instance = MediaStreamServer()

        fun get(): MediaStreamServer = instance
    }
}
