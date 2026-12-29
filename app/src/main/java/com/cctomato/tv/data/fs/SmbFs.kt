package com.cctomato.tv.data.fs

import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileEntryFactory as EntryFactory
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.util.Logger
import com.cctomato.tv.util.PathGuard
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * SMB 客户端（基于 smbj 0.13.0）：
 * 支持 SMB2/3、NTLMv2、域、445 端口；大文件按 Range 随机读，不整文件下载。
 *
 * 逻辑路径统一以 `/` 开头，相对共享根（share）下的 `rootPath`。
 */
class SmbFs(private val source: FileSource, private val password: String) : FileSystemClient {

    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var share: DiskShare? = null
    /** 共享根下的相对根路径（不带前后斜杠） */
    private val rootPrefix: String = source.rootPath.trim().trim('/')

    private fun smbPath(path: String): String {
        val clean = PathGuard.normalize(path).trim('/')
        val parts = mutableListOf<String>()
        if (rootPrefix.isNotEmpty()) parts.add(rootPrefix)
        if (clean.isNotEmpty()) parts.add(clean)
        return parts.joinToString("\\")
    }

    @Synchronized
    private fun ensureConnected() {
        if (share != null) return
        try {
            val c = SMBClient()
            client = c
            val conn = c.connect(source.host, if (source.port > 0) source.port else 445)
            connection = conn
            val auth = AuthenticationContext(source.username, password.toCharArray(), source.domain)
            val session = conn.authenticate(auth)
            val diskShare = session.connectShare(source.share) as? DiskShare
                ?: throw FsError(FsErrorKind.SERVER, "无法连接共享 ${source.share}")
            share = diskShare
            Logger.info("SmbFs", "已连接 ${source.host}:${source.port} share=${source.share}")
        } catch (e: SMBApiException) {
            closeQuietly()
            throw mapSmbError(e)
        } catch (e: IOException) {
            closeQuietly()
            throw FsError(FsErrorKind.NETWORK, e.message ?: "io")
        } catch (e: Exception) {
            closeQuietly()
            if (e is FsError) throw e
            throw FsError(FsErrorKind.NETWORK, e.message ?: "")
        }
    }

    private fun mapSmbError(e: SMBApiException): FsError {
        val status = e.status?.value ?: 0L
        return when (status) {
            0xC000000FL -> FsError(FsErrorKind.AUTH, "用户名或密码不正确")
            in 0xC0000000..0xC0000000 + 0x0FF -> when (status) {
                0xC000000DL, 0xC00000BBL -> FsError(FsErrorKind.AUTH, "认证失败")
                0xC0000034L -> FsError(FsErrorKind.NOT_FOUND, "不存在")
                0xC0000022L -> FsError(FsErrorKind.PERMISSION, "没有访问权限")
                0xC0000011L -> FsError(FsErrorKind.NOT_FOUND, "文件结束")
                else -> FsError(FsErrorKind.SERVER, "SMB 状态码 0x${status.toString(16)}")
            }
            else -> FsError(FsErrorKind.SERVER, "SMB 状态码 0x${status.toString(16)}")
        }
    }

    private fun isDirectoryEntry(info: FileIdBothDirectoryInformation): Boolean {
        return (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
    }

    override suspend fun list(path: String): List<FileEntry> = withContext(Dispatchers.IO) {
        ensureConnected()
        val shareRef = share ?: throw FsError(FsErrorKind.NETWORK, "未连接")
        val clean = PathGuard.normalize(path)
        try {
            val smb = smbPath(clean)
            val children = shareRef.list(smb)
            val out = ArrayList<FileEntry>()
            for (info in children) {
                val name = info.fileName
                if (name == "." || name == "..") continue
                val childPath = PathGuard.join(clean, name)
                if (isDirectoryEntry(info)) {
                    out.add(EntryFactory.directory(name, childPath, info.lastWriteTime.toEpochMillis()))
                } else {
                    out.add(
                        EntryFactory.file(
                            name, childPath, info.endOfFile, info.lastWriteTime.toEpochMillis(), ""
                        )
                    )
                }
            }
            out
        } catch (e: SMBApiException) {
            throw mapSmbError(e)
        } catch (e: FsError) {
            throw e
        } catch (e: Exception) {
            throw FsError(FsErrorKind.SERVER, e.message ?: "")
        }
    }

    override suspend fun stat(path: String): FileEntry = withContext(Dispatchers.IO) {
        ensureConnected()
        val shareRef = share ?: throw FsError(FsErrorKind.NETWORK, "未连接")
        val clean = PathGuard.normalize(path)
        try {
            val info = shareRef.getFileInformation(smbPath(clean))
            val name = if (clean == "/") source.share else clean.substringAfterLast('/')
            val modified = info.basicInformation.lastWriteTime.toEpochMillis()
            if (info.standardInformation.isDirectory) {
                EntryFactory.directory(name, clean, modified)
            } else {
                EntryFactory.file(name, clean, info.standardInformation.endOfFile, modified, "")
            }
        } catch (e: SMBApiException) {
            throw mapSmbError(e)
        } catch (e: FsError) {
            throw e
        } catch (e: Exception) {
            throw FsError(FsErrorKind.SERVER, e.message ?: "")
        }
    }

    override suspend fun readRange(path: String, position: Long, length: Int): ByteArray =
        withContext(Dispatchers.IO) {
            if (length <= 0) return@withContext ByteArray(0)
            ensureConnected()
            val shareRef = share ?: throw FsError(FsErrorKind.NETWORK, "未连接")
            val smb = smbPath(path)
            try {
                shareRef.open(
                    smb,
                    setOf(AccessMask.GENERIC_READ),
                    setOf(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null
                ).use { entry ->
                    val file = entry as? com.hierynomus.smbj.share.File
                        ?: throw FsError(FsErrorKind.SERVER, "不是文件")
                    val buffer = ByteArray(length)
                    val read = file.read(buffer, position, 0, length)
                    if (read < length) buffer.copyOf(maxOf(read, 0)) else buffer
                }
            } catch (e: SMBApiException) {
                // STATUS_END_OF_FILE 视为正常结束
                if (e.status?.value == 0xC0000011L) return@withContext ByteArray(0)
                throw mapSmbError(e)
            } catch (e: FsError) {
                throw e
            } catch (e: Exception) {
                throw FsError(FsErrorKind.NETWORK, e.message ?: "")
            }
        }

    override suspend fun testConnection() {
        withContext(Dispatchers.IO) {
            ensureConnected()
            val shareRef = share ?: throw FsError(FsErrorKind.NETWORK, "未连接")
            try {
                shareRef.list(smbPath("/"))
            } catch (e: SMBApiException) {
                throw mapSmbError(e)
            }
        }
    }

    override suspend fun close() {
        closeQuietly()
    }

    @Synchronized
    private fun closeQuietly() {
        try {
            share?.close()
        } catch (_: Exception) {
        }
        try {
            connection?.close()
        } catch (_: Exception) {
        }
        try {
            client?.close()
        } catch (_: Exception) {
        }
        share = null
        connection = null
        client = null
    }
}
