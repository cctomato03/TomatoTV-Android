package com.cctomato.tv.data.fs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileEntryFactory
import com.cctomato.tv.util.PathGuard
import java.io.IOException
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * FTP / FTPS（隐式 TLS，端口 990；端口 21 时按显式 AUTH TLS 处理）。
 * 基于 commons-net，支持被动模式、MLSD/LIST、SIZE、MDTM、REST+RETR 随机读。
 */
class FtpFs(
    private val host: String,
    private val port: Int,
    private val username: String,
    private val password: String,
    rootPath: String,
    private val secure: Boolean
) : FileSystemClient {

    private val root: String = rootPath.trim('/')
    private val mutex = Mutex()
    private var client: FTPClient? = null

    private fun ftpPath(path: String): String {
        val clean = PathGuard.normalize(path).trim('/')
        val parts = listOf(root, clean).filter { it.isNotEmpty() }
        return "/" + parts.joinToString("/")
    }

    private fun ensure(): FTPClient {
        val existing = client
        if (existing != null && existing.isConnected) {
            return existing
        }
        val c: FTPClient = if (secure) FTPSClient(port != 21) else FTPClient()
        c.setConnectTimeout(12000)
        c.setDefaultTimeout(15000)
        c.setDataTimeout(java.time.Duration.ofSeconds(20))
        c.setControlEncoding("UTF-8")
        try {
            c.connect(host, port)
            if (!FTPReply.isPositiveCompletion(c.replyCode)) {
                runCatching { c.disconnect() }
                throw FsError(FsErrorKind.NETWORK, "FTP 服务端拒绝连接 ${c.replyCode}")
            }
            if (!c.login(username, password)) {
                runCatching { c.disconnect() }
                throw FsError(FsErrorKind.AUTH, "用户名或密码不正确")
            }
            if (c is FTPSClient && port == 21) {
                // 显式 FTPS：登录后升级数据通道
                c.execPBSZ(0)
                c.execPROT("P")
            }
            c.enterLocalPassiveMode()
            c.setFileType(FTP.BINARY_FILE_TYPE)
            client = c
            return c
        } catch (err: FsError) {
            throw err
        } catch (err: SocketTimeoutException) {
            runCatching { c.disconnect() }
            throw FsError(FsErrorKind.TIMEOUT, "连接超时")
        } catch (err: IOException) {
            runCatching { c.disconnect() }
            throw FsError(FsErrorKind.NETWORK, "连接失败，请检查地址和网络")
        }
    }

    private fun mapError(err: Throwable): FsError {
        if (err is FsError) return err
        if (err is SocketTimeoutException) return FsError(FsErrorKind.TIMEOUT, "连接超时")
        if (err is java.io.FileNotFoundException) return FsError(FsErrorKind.NOT_FOUND, "目录不存在或已被移动")
        return FsError(FsErrorKind.NETWORK, "连接失败，请检查地址和网络")
    }

    private fun listEntries(c: FTPClient, path: String): Array<FTPFile>? {
        val abs = ftpPath(path)
        var files: Array<FTPFile>? = try {
            c.mlistDir(abs)
        } catch (err: IOException) {
            null
        }
        if (files == null || files.isEmpty()) {
            files = try {
                c.listFiles(abs)
            } catch (err: IOException) {
                null
            }
        }
        if (files == null || files.isEmpty()) {
            // 部分服务端只支持对当前目录列举
            val changed = try {
                c.changeWorkingDirectory(abs)
            } catch (err: IOException) {
                false
            }
            if (changed) {
                files = try {
                    c.mlistDir()
                } catch (err: IOException) {
                    try {
                        c.listFiles()
                    } catch (err2: IOException) {
                        null
                    }
                }
            }
        }
        return files
    }

    private fun toEntry(file: FTPFile, parentPath: String): FileEntry {
        val name = file.name
        val childPath = PathGuard.join(parentPath, name)
        val modified = file.timestamp?.timeInMillis ?: 0L
        if (file.isDirectory) {
            return FileEntryFactory.directory(name, childPath, modified)
        }
        return FileEntryFactory.file(name, childPath, file.size.coerceAtLeast(0), modified, "")
    }

    override suspend fun list(path: String): List<FileEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val c = ensure()
                val files = listEntries(c, path)
                    ?: throw FsError(FsErrorKind.NOT_FOUND, "目录不存在或已被移动")
                if (files.isEmpty() && path != "/" && !dirExists(c, path)) {
                    throw FsError(FsErrorKind.NOT_FOUND, "目录不存在或已被移动")
                }
                files.filter { it.name != "." && it.name != ".." }
                    .map { toEntry(it, PathGuard.normalize(path)) }
            } catch (err: Throwable) {
                throw mapError(err)
            }
        }
    }

    private fun dirExists(c: FTPClient, path: String): Boolean {
        return try {
            c.changeWorkingDirectory(ftpPath(path))
        } catch (err: IOException) {
            false
        }
    }

    override suspend fun stat(path: String): FileEntry = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val c = ensure()
                val normalized = PathGuard.normalize(path)
                if (normalized == "/") {
                    return@withLock FileEntryFactory.directory("/", "/", 0)
                }
                val parent = PathGuard.parent(normalized)
                val name = PathGuard.segments(normalized).last()
                val files = listEntries(c, parent)
                val hit = files?.firstOrNull { it.name == name }
                if (hit != null) {
                    return@withLock toEntry(hit, parent)
                }
                // 回退：尝试直接取大小与时间
                val abs = ftpPath(normalized)
                if (dirExists(c, normalized)) {
                    return@withLock FileEntryFactory.directory(name, normalized, 0)
                }
                val sizeText = try {
                    c.getSize(abs)
                } catch (err: IOException) {
                    null
                }
                if (sizeText != null) {
                    var modified = 0L
                    try {
                        val text = c.getModificationTime(abs)
                        if (!text.isNullOrEmpty() && text.length >= 14) {
                            val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
                            fmt.timeZone = TimeZone.getTimeZone("UTC")
                            modified = fmt.parse(text.substring(0, 14))?.time ?: 0L
                        }
                    } catch (err: Exception) {
                        // 忽略时间解析失败
                    }
                    return@withLock FileEntryFactory.file(name, normalized, sizeText.toLongOrNull() ?: 0L, modified, "")
                }
                throw FsError(FsErrorKind.NOT_FOUND, "目录不存在或已被移动")
            } catch (err: Throwable) {
                throw mapError(err)
            }
        }
    }

    override suspend fun readRange(path: String, position: Long, length: Int): ByteArray =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val c = try {
                    ensure()
                } catch (err: Throwable) {
                    throw mapError(err)
                }
                val abs = ftpPath(path)
                var stream: java.io.InputStream? = null
                try {
                    c.setRestartOffset(position)
                    stream = c.retrieveFileStream(abs)
                        ?: throw FsError(FsErrorKind.NOT_FOUND, "目录不存在或已被移动")
                    val buffer = ByteArray(length.coerceAtLeast(0))
                    var total = 0
                    while (total < buffer.size) {
                        val read = stream.read(buffer, total, buffer.size - total)
                        if (read <= 0) break
                        total += read
                    }
                    try {
                        stream.close()
                    } catch (err: IOException) {
                        // ignore
                    }
                    stream = null
                    runCatching { c.completePendingCommand() }
                    if (total == buffer.size) buffer else buffer.copyOf(total)
                } catch (err: Throwable) {
                    throw mapError(err)
                } finally {
                    if (stream != null) {
                        runCatching { stream.close() }
                        runCatching { c.completePendingCommand() }
                    }
                }
            }
        }

    override suspend fun testConnection() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                try {
                    val c = ensure()
                    c.changeWorkingDirectory(ftpPath("/"))
                } catch (err: Throwable) {
                    throw mapError(err)
                }
            }
        }
    }

    override suspend fun close() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val c = client
                client = null
                if (c != null) {
                    runCatching { if (c.isConnected) c.logout() }
                    runCatching { if (c.isConnected) c.disconnect() }
                }
            }
        }
    }
}
