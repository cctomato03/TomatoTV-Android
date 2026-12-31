package com.cctomato.tv.data.repo

import android.content.Context
import com.cctomato.tv.data.cache.RemoteCache
import com.cctomato.tv.data.fs.FileSystemClient
import com.cctomato.tv.data.fs.FtpFs
import com.cctomato.tv.data.fs.FsError
import com.cctomato.tv.data.fs.FsErrorKind
import com.cctomato.tv.data.fs.LocalFs
import com.cctomato.tv.data.fs.PlayableMedia
import com.cctomato.tv.data.fs.SmbFs
import com.cctomato.tv.data.fs.WebDavFs
import com.cctomato.tv.data.store.SourceStore
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.model.SourceType
import com.cctomato.tv.server.MediaStreamServer
import com.cctomato.tv.util.CustomHeaders
import com.cctomato.tv.util.Logger

/**
 * 来源 -> FileSystemClient 的统一入口（对齐鸿蒙 FileRepository.ets）。
 * 按来源 id 缓存 client；来源变更时由调用方 invalidate。
 */
class FileRepository(
    private val context: Context,
    private val sourceStore: SourceStore,
    private val cache: RemoteCache
) {
    private val clients = HashMap<String, FileSystemClient>()

    @Synchronized
    private fun clientFor(source: FileSource): FileSystemClient {
        clients[source.id]?.let { return it }
        val password = sourceStore.passwordOf(source)
        val client: FileSystemClient = when (source.type) {
            SourceType.LOCAL -> LocalFs(context, source.localUri)
            SourceType.WEBDAV -> WebDavFs(source.url, source.username, password, CustomHeaders.parse(source.customHeaders))
            SourceType.FTP -> FtpFs(source.host, source.port, source.username, password, source.rootPath, source.secure)
            SourceType.SMB -> SmbFs(source, password)
        }
        clients[source.id] = client
        return client
    }

    suspend fun invalidate(sourceId: String) {
        MediaStreamServer.get().release(sourceId)
        val client = synchronized(this) { clients.remove(sourceId) }
        if (client != null) {
            try {
                client.close()
            } catch (err: Exception) {
                Logger.warn("FileRepository", "关闭来源连接失败")
            }
        }
    }

    suspend fun list(source: FileSource, path: String): List<FileEntry> = clientFor(source).list(path)

    suspend fun stat(source: FileSource, path: String): FileEntry = clientFor(source).stat(path)

    suspend fun test(source: FileSource) {
        // 测试连接使用临时 client，避免把失败的连接缓存起来
        val password = sourceStore.passwordOf(source)
        val client: FileSystemClient = when (source.type) {
            SourceType.LOCAL -> LocalFs(context, source.localUri)
            SourceType.WEBDAV -> WebDavFs(source.url, source.username, password, CustomHeaders.parse(source.customHeaders))
            SourceType.FTP -> FtpFs(source.host, source.port, source.username, password, source.rootPath, source.secure)
            SourceType.SMB -> SmbFs(source, password)
        }
        try {
            client.testConnection()
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun readRange(source: FileSource, path: String, position: Long, length: Int): ByteArray =
        clientFor(source).readRange(path, position, length)

    /** 就地物化：本机返回原始 URI 或文件路径；远程先落缓存再返回本地路径 */
    suspend fun materializeToPath(source: FileSource, entry: FileEntry): String {
        if (source.type == SourceType.LOCAL) {
            // file:// 目录来源直接返回真实路径（供 BitmapFactory/ExifInterface/MetadataRetriever 使用）；
            // SAF content:// 来源返回 content URI。
            val local = synchronized(this) { clients[source.id] } as? LocalFs
            local?.pathFor(entry.path)?.let { return it }
            return localContentUri(source, entry.path)
        }
        return cache.download(clientFor(source), source.id, entry.path, entry.size)
    }

    /** 本机来源：把逻辑路径映射成 SAF DocumentFile 的 content:// URI（失败返回空串） */
    fun localContentUri(source: FileSource, path: String): String {
        if (source.type != SourceType.LOCAL) return ""
        val client = clientFor(source) as? LocalFs ?: return ""
        return client.uriFor(path)?.toString() ?: ""
    }

    /**
     * 媒体播放句柄（对齐鸿蒙 playable()）：
     * - 本机与远程统一注册到本机回环 HTTP 代理，mpv 直接吃 http URL（带 Range 边播边读，不整文件下载）。
     * - 返回 PlayableMedia(url, mime, size)。
     */
    suspend fun playable(source: FileSource, entry: FileEntry, allowStream: Boolean = true): PlayableMedia {
        val mime = FileKinds.mimeOfKind(entry.kind, entry.name)
        var size = entry.size
        if (size <= 0) {
            try {
                size = stat(source, entry.path).size
            } catch (err: Exception) {
                Logger.warn("FileRepository", "读取流式播放文件大小失败")
            }
        }
        if (allowStream) {
            val client = clientFor(source)
            val url = MediaStreamServer.get().register(client, source.id, entry.path, size, mime)
            if (url.isNotEmpty()) return PlayableMedia(url, mime, size)
        }
        // 回退：整文件缓存后以 file:// 交给播放器
        val localPath = cache.download(clientFor(source), source.id, entry.path, size)
        return PlayableMedia("file://$localPath", mime, size)
    }

    suspend fun closeAll() {
        val all = synchronized(this) { clients.values.toList() }
        synchronized(this) { clients.clear() }
        for (client in all) {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }
}
