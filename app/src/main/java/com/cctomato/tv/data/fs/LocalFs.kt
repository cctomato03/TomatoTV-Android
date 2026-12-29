package com.cctomato.tv.data.fs

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileEntryFactory
import com.cctomato.tv.util.Logger
import com.cctomato.tv.util.PathGuard
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile

/**
 * 本机目录（SAF 目录树）。
 *
 * - `localUri` 形如 `content://com.android.externalstorage.documents/tree/primary%3ADownload`；
 * - 也兼容 `file://` 绝对路径（应用私有目录等）。
 * - 逻辑路径统一以 `/` 开头，相对目录树根；越界路径会被拒绝。
 */
class LocalFs(private val context: Context, private val localUri: String) : FileSystemClient {

    private val treeUri: Uri? = if (localUri.startsWith("content://")) Uri.parse(localUri) else null
    /** OpenDocument 选中的单文件（非目录树）：content://.../document/... */
    private val singleUri: Uri? = if (localUri.startsWith("content://") && !localUri.contains("/tree/")) treeUri else null
    private val rootDir: File? = if (localUri.startsWith("file://")) File(Uri.parse(localUri).path ?: localUri.removePrefix("file://")) else null
    private val cache = LinkedHashMap<String, DocumentFile>()

    private fun resolve(path: String): DocumentFile {
        if (singleUri != null) {
            val doc = DocumentFile.fromSingleUri(context, singleUri)
                ?: throw FsError(FsErrorKind.PERMISSION, "无法访问该文件")
            if (!doc.exists()) throw FsError(FsErrorKind.PERMISSION, "文件授权已失效")
            // 单文件来源的 "/" 与 "/<name>" 都指向同一个文件
            if (PathGuard.segments(path).size <= 1) return doc
            throw FsError(FsErrorKind.NOT_FOUND, "单文件来源不支持子路径")
        }
        val root = treeUri?.let { DocumentFile.fromTreeUri(context, it) }
            ?: throw FsError(FsErrorKind.PERMISSION, "未选择本机目录")
        if (!root.exists()) {
            throw FsError(FsErrorKind.PERMISSION, "目录授权已失效")
        }
        val normalized = PathGuard.normalize(path)
        cache[normalized]?.let { if (it.exists()) return it }
        var current = root
        for (segment in PathGuard.segments(normalized)) {
            val next = current.findFile(segment)
                ?: throw FsError(FsErrorKind.NOT_FOUND, "未找到 $segment")
            current = next
        }
        cache[normalized] = current
        if (cache.size > 64) {
            val first = cache.keys.first()
            if (first != normalized) cache.remove(first)
        }
        return current
    }

    private fun toEntry(path: String, doc: DocumentFile): FileEntry {
        val name = doc.name ?: path.substringAfterLast('/')
        return if (doc.isDirectory) {
            FileEntryFactory.directory(name, path, doc.lastModified())
        } else {
            FileEntryFactory.file(name, path, doc.length(), doc.lastModified(), doc.type ?: "")
        }
    }

    private fun ensureAllowed(path: String): String {
        val normalized = PathGuard.normalize(path)
        if (!PathGuard.isUnder("/", normalized)) {
            throw FsError(FsErrorKind.PERMISSION, "路径越界")
        }
        return normalized
    }

    /** 逻辑路径 -> 真实 URI（SAF content:// 或 file://），用于系统打开/分享 */
    fun uriFor(path: String): Uri? {
        val normalized = PathGuard.normalize(path)
        return try {
            if (rootDir != null) {
                Uri.fromFile(File(rootDir, normalized))
            } else {
                resolve(normalized).uri
            }
        } catch (err: Exception) {
            null
        }
    }

    /** 逻辑路径 -> 可直接交给 MediaMetadataRetriever / ExifInterface 的文件路径（本机 file:// 来源） */
    fun pathFor(path: String): String? {
        val normalized = PathGuard.normalize(path)
        return try {
            if (rootDir != null) File(rootDir, normalized).absolutePath else null
        } catch (err: Exception) {
            null
        }
    }

    override suspend fun list(path: String): List<FileEntry> {
        val normalized = ensureAllowed(path)
        return try {
            if (singleUri != null) {
                val doc = resolve(normalized)
                return listOf(toEntry("/" + (doc.name ?: "file"), doc))
            }
            if (rootDir != null) {
                val dir = File(rootDir, normalized)
                if (!dir.exists()) throw FsError(FsErrorKind.NOT_FOUND, "目录不存在")
                if (!dir.isDirectory) throw FsError(FsErrorKind.NOT_FOUND, "不是目录")
                if (!dir.canRead()) throw FsError(FsErrorKind.PERMISSION, "没有权限")
                dir.listFiles()?.map { f ->
                    val childPath = PathGuard.join(normalized, f.name)
                    if (f.isDirectory) FileEntryFactory.directory(f.name, childPath, f.lastModified())
                    else FileEntryFactory.file(f.name, childPath, f.length(), f.lastModified(), "")
                } ?: emptyList()
            } else {
                val doc = resolve(normalized)
                if (!doc.isDirectory) throw FsError(FsErrorKind.NOT_FOUND, "不是目录")
                if (!doc.canRead()) throw FsError(FsErrorKind.PERMISSION, "没有权限")
                (doc.listFiles()).map { child ->
                    val name = child.name ?: ""
                    toEntry(PathGuard.join(normalized, name), child)
                }
            }
        } catch (e: SecurityException) {
            throw FsError(FsErrorKind.PERMISSION, e.message ?: "")
        } catch (e: FsError) {
            throw e
        } catch (e: Exception) {
            Logger.warn("LocalFs", "列出目录失败: ${e.message}")
            throw FsError(FsErrorKind.NOT_FOUND, e.message ?: "")
        }
    }

    override suspend fun stat(path: String): FileEntry {
        val normalized = ensureAllowed(path)
        return try {
            if (rootDir != null) {
                val f = File(rootDir, normalized)
                if (!f.exists()) throw FsError(FsErrorKind.NOT_FOUND, "不存在")
                val name = if (normalized == "/") (rootDir.name.ifEmpty { "/" }) else f.name
                if (f.isDirectory) FileEntryFactory.directory(name, normalized, f.lastModified())
                else FileEntryFactory.file(name, normalized, f.length(), f.lastModified(), "")
            } else {
                val doc = resolve(normalized)
                if (!doc.exists()) throw FsError(FsErrorKind.NOT_FOUND, "不存在")
                toEntry(normalized, doc)
            }
        } catch (e: SecurityException) {
            throw FsError(FsErrorKind.PERMISSION, e.message ?: "")
        }
    }

    override suspend fun readRange(path: String, position: Long, length: Int): ByteArray {
        val normalized = ensureAllowed(path)
        if (length <= 0) return ByteArray(0)
        return try {
            if (rootDir != null) {
                val f = File(rootDir, normalized)
                if (!f.exists()) throw FsError(FsErrorKind.NOT_FOUND, "不存在")
                RandomAccessFile(f, "r").use { raf ->
                    if (position >= raf.length()) return ByteArray(0)
                    raf.seek(position)
                    val size = minOf(length.toLong(), raf.length() - position).toInt()
                    val buffer = ByteArray(size)
                    var read = 0
                    while (read < size) {
                        val n = raf.read(buffer, read, size - read)
                        if (n < 0) break
                        read += n
                    }
                    if (read == size) buffer else buffer.copyOf(read)
                }
            } else {
                val doc = resolve(normalized)
                // 每次读取使用独立 fd：FileInputStream 关闭时会关闭共享的 FileDescriptor，
                // 缓存 ParcelFileDescriptor 会导致第二次读取 EBADF。
                val pfd = context.contentResolver.openFileDescriptor(doc.uri, "r")
                    ?: throw FsError(FsErrorKind.PERMISSION, "无法打开文件")
                pfd.use {
                    FileInputStream(it.fileDescriptor).use { fis ->
                        val channel = fis.channel
                        channel.position(position)
                        val total = maxOf(0L, doc.length() - position)
                        val want = minOf(length.toLong(), total).toInt()
                        val buffer = ByteArray(want)
                        var read = 0
                        while (read < want) {
                            val n = channel.read(java.nio.ByteBuffer.wrap(buffer, read, want - read))
                            if (n <= 0) break
                            read += n
                        }
                        if (read == want) buffer else buffer.copyOf(read)
                    }
                }
            }
        } catch (e: SecurityException) {
            throw FsError(FsErrorKind.PERMISSION, e.message ?: "")
        } catch (e: FsError) {
            throw e
        } catch (e: Exception) {
            throw FsError(FsErrorKind.CACHE, e.message ?: "")
        }
    }

    override suspend fun testConnection() {
        if (singleUri != null) {
            val doc = DocumentFile.fromSingleUri(context, singleUri)
                ?: throw FsError(FsErrorKind.PERMISSION, "无法访问该文件")
            if (!doc.exists() || !doc.canRead()) throw FsError(FsErrorKind.PERMISSION, "没有访问该文件的权限")
            return
        }
        if (rootDir != null) {
            if (!rootDir.exists() || !rootDir.isDirectory) {
                throw FsError(FsErrorKind.PERMISSION, "目录不存在或不可读")
            }
            if (!rootDir.canRead()) throw FsError(FsErrorKind.PERMISSION, "没有读取权限")
            return
        }
        val uri = treeUri ?: throw FsError(FsErrorKind.PERMISSION, "未选择目录")
        val root = DocumentFile.fromTreeUri(context, uri)
            ?: throw FsError(FsErrorKind.PERMISSION, "无法访问目录")
        if (!root.exists() || !root.canRead()) {
            throw FsError(FsErrorKind.PERMISSION, "没有访问该目录的权限，请重新选择目录")
        }
    }

    override suspend fun close() {
        cache.clear()
    }
}
