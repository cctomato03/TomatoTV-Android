package com.cctomato.tv.data.fs

import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileEntryFactory
import com.cctomato.tv.model.SourceUrl
import com.cctomato.tv.util.CustomHeaders
import com.cctomato.tv.util.Logger
import com.cctomato.tv.util.PathGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * WebDAV 客户端（对齐鸿蒙 WebDavFileSystem）：
 * PROPFIND Depth 1 列表、Basic Auth、207 XML 解析、Range 读取、错误码映射。
 */
class WebDavFs(
    baseUrl: String,
    private val username: String,
    private val password: String,
    /** 来源配置的自定义 Header（列目录、stat、Range 读取、测试连接全部携带） */
    private val customHeaders: List<CustomHeaders.Field> = emptyList()
) : FileSystemClient {

    private val baseUrl: String = baseUrl.trim().trimEnd('/')
    /** 服务器上基础 URL 的路径（如 /dav），用于识别 PROPFIND 返回的自身条目 */
    private val basePath: String = runCatching {
        java.net.URI(baseUrl).path?.trimEnd('/') ?: ""
    }.getOrDefault("")
    private val authHeader: String? =
        if (username.isNotEmpty() || password.isNotEmpty()) Credentials.basic(username, password) else null

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun urlFor(path: String): String {
        val clean = PathGuard.normalize(path)
        if (clean == "/") {
            return "$baseUrl/"
        }
        return "$baseUrl/${SourceUrl.encodePath(clean)}"
    }

    private fun authRequest(url: String): Request.Builder {
        val builder = Request.Builder().url(url)
        // 先写自定义 Header：同名的 Authorization（已填用户名密码时）、Range、Depth、Content-Type
        // 随后由应用覆盖，避免用户配置破坏 Range 播放或认证
        for (header in customHeaders) {
            builder.header(header.name, header.value)
        }
        if (authHeader != null) {
            builder.header("Authorization", authHeader)
        }
        return builder
    }

    private suspend fun propfind(path: String, depth: String): String = withContext(Dispatchers.IO) {
        val url = urlFor(path)
        val request = authRequest(url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", depth)
            .build()
        try {
            http.newCall(request).execute().use { response ->
                val code = response.code
                if (code == 207 || code == 200) {
                    return@withContext response.body?.string() ?: ""
                }
                throw mapStatus(code)
            }
        } catch (e: FsError) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw FsError(FsErrorKind.TIMEOUT, e.message ?: "timeout")
        } catch (e: IOException) {
            throw FsError(FsErrorKind.NETWORK, e.message ?: "io")
        } catch (e: Exception) {
            throw mapException(e)
        }
    }

    override suspend fun list(path: String): List<FileEntry> {
        val clean = PathGuard.normalize(path)
        val xml = propfind(clean, "1")
        val items = WebDavXml.parse(xml)
        val selfPath = selfPathOf(basePath, clean)
        val out = ArrayList<FileEntry>()
        for (item in items) {
            val itemPath = WebDavXml.pathOfHref(item.href)
            if (isSelfPath(itemPath, selfPath) || isSelfPath(itemPath, clean)) {
                continue
            }
            val name = item.name
            if (name.isEmpty()) {
                continue
            }
            val childPath = PathGuard.join(clean, name)
            if (item.isDirectory) {
                out.add(FileEntryFactory.directory(name, childPath, item.modified))
            } else {
                out.add(FileEntryFactory.file(name, childPath, item.size, item.modified, ""))
            }
        }
        return out
    }

    override suspend fun stat(path: String): FileEntry {
        val clean = PathGuard.normalize(path)
        if (clean == "/") {
            return FileEntryFactory.directory("", "/", 0)
        }
        val xml = propfind(clean, "0")
        val items = WebDavXml.parse(xml)
        if (items.isEmpty()) {
            throw FsError(FsErrorKind.NOT_FOUND, "empty stat")
        }
        val item = items[0]
        val name = item.name.ifEmpty { clean.substringAfterLast('/') }
        return if (item.isDirectory) {
            FileEntryFactory.directory(name, clean, item.modified)
        } else {
            FileEntryFactory.file(name, clean, item.size, item.modified, "")
        }
    }

    override suspend fun readRange(path: String, position: Long, length: Int): ByteArray = withContext(Dispatchers.IO) {
        if (length <= 0) {
            return@withContext ByteArray(0)
        }
        val url = urlFor(path)
        val end = position + length - 1
        val request = authRequest(url)
            .header("Range", "bytes=$position-$end")
            .get()
            .build()
        try {
            http.newCall(request).execute().use { response ->
                val code = response.code
                if (code == 206 || code == 200) {
                    val bytes = response.body?.bytes() ?: ByteArray(0)
                    if (bytes.isEmpty()) {
                        Logger.warn("WebDav", "Range 读取返回空数据 status=$code")
                    }
                    return@withContext bytes
                }
                if (code == 416) {
                    return@withContext ByteArray(0)
                }
                throw mapStatus(code)
            }
        } catch (e: FsError) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw FsError(FsErrorKind.TIMEOUT, e.message ?: "timeout")
        } catch (e: IOException) {
            throw FsError(FsErrorKind.NETWORK, e.message ?: "io")
        } catch (e: Exception) {
            throw mapException(e)
        }
    }

    override suspend fun testConnection() {
        propfind("/", "0")
    }

    override suspend fun close() {
        try {
            http.dispatcher.executorService.shutdown()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val PROPFIND_BODY: String =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                "<d:propfind xmlns:d=\"DAV:\"><d:prop>" +
                "<d:displayname/><d:resourcetype/><d:getcontentlength/><d:getlastmodified/>" +
                "</d:prop></d:propfind>"

        private fun mapStatus(code: Int): FsError {
            return when (code) {
                401, 403 -> FsError(FsErrorKind.AUTH, "status $code")
                404 -> FsError(FsErrorKind.NOT_FOUND, "status $code")
                in 500..599 -> FsError(FsErrorKind.SERVER, "status $code")
                else -> FsError(FsErrorKind.SERVER, "status $code")
            }
        }

        private fun mapException(err: Exception): FsError {
            val message = err.message ?: ""
            if (err is FsError) {
                return err
            }
            if (message.contains("timeout", ignoreCase = true)) {
                return FsError(FsErrorKind.TIMEOUT, message)
            }
            if (err is java.net.UnknownHostException || err is java.net.ConnectException) {
                return FsError(FsErrorKind.NETWORK, message)
            }
            return FsError(FsErrorKind.NETWORK, message)
        }

        private fun trimTrailingSlash(path: String): String {
            return if (path.endsWith("/") && path.length > 1) path.substring(0, path.length - 1) else path
        }

        private fun selfPathOf(basePath: String, path: String): String {
            val base = trimTrailingSlash(basePath)
            val clean = PathGuard.normalize(path)
            if (base.isEmpty() || base == "/") {
                return clean
            }
            // clean 已以 / 开头，直接拼接，避免出现 "/dav//相册" 导致自身条目比对失败
            return trimTrailingSlash("$base$clean")
        }

        /**
         * 判断 href 是否指向 PROPFIND 的自身条目。
         * 先逐字比较；再兜底“自身是 selfPath 后缀”，用于反向代理/URL 重写后
         * href 不带完整 base 前缀的服务端。同名真实子目录的路径比 selfPath 更长，
         * 不会被后缀规则误删。
         */
        private fun isSelfPath(itemPath: String, selfPath: String): Boolean {
            val target = normalizeHrefPath(itemPath)
            val self = normalizeHrefPath(selfPath)
            if (target == self) {
                return true
            }
            return target.length < self.length && self.endsWith(target)
        }

        /** 仅做尾斜杠归一；pathOfHref 与 URI.path 已解码一次，这里不能再解码 */
        private fun normalizeHrefPath(path: String): String {
            val trimmed = trimTrailingSlash(path.trim())
            return if (trimmed.isEmpty()) "/" else trimmed
        }
    }
}
