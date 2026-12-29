package com.cctomato.tv.data.fs

import com.cctomato.tv.model.FileEntry

/** 可播放媒体：统一交给本机回环代理，mpv 只需要一个 URL */
data class PlayableMedia(
    val url: String,
    val mimeType: String,
    val size: Long
)

/** 统一文件系统接口（对齐鸿蒙 FileSystemClient.ets） */
interface FileSystemClient {
    suspend fun list(path: String): List<FileEntry>
    suspend fun stat(path: String): FileEntry
    suspend fun readRange(path: String, position: Long, length: Int): ByteArray
    suspend fun testConnection()
    suspend fun close()
}

enum class FsErrorKind { NOT_FOUND, PERMISSION, AUTH, TIMEOUT, NETWORK, SERVER, UNSUPPORTED, CACHE, UNKNOWN }

class FsError(val kind: FsErrorKind, detail: String = "") : Exception(detail)

/** 统一中文文案（规范 §13），UI 直接使用 */
object FsErrorText {
    const val NOT_FOUND = "目录不存在或已被移动"
    const val PERMISSION = "没有访问该目录的权限，请重新选择目录"
    const val NETWORK = "连接失败，请检查地址和网络"
    const val AUTH = "用户名或密码不正确"
    const val TIMEOUT = "连接超时"
    const val DECODE = "这个媒体无法解码或格式不受支持"
    const val CACHE = "缓存读写失败"
    const val EMPTY = "这个目录是空的"
    const val NO_MATCH = "没有找到匹配的文件"
    const val UNSUPPORTED = "当前版本暂不支持该来源类型"
    const val SERVER = "服务端返回异常，请稍后重试"

    fun of(kind: FsErrorKind): String = when (kind) {
        FsErrorKind.NOT_FOUND -> NOT_FOUND
        FsErrorKind.PERMISSION -> PERMISSION
        FsErrorKind.AUTH -> AUTH
        FsErrorKind.TIMEOUT -> TIMEOUT
        FsErrorKind.NETWORK -> NETWORK
        FsErrorKind.UNSUPPORTED -> UNSUPPORTED
        FsErrorKind.CACHE -> CACHE
        FsErrorKind.SERVER -> SERVER
        else -> NETWORK
    }
}

/** 把任意异常转换成带 kind 的 FsError，便于 UI 展示统一文案 */
fun Throwable.toFsError(fallback: FsErrorKind): FsError {
    if (this is FsError) return this
    val kind = when (this) {
        is java.net.SocketTimeoutException, is java.util.concurrent.TimeoutException -> FsErrorKind.TIMEOUT
        is java.net.UnknownHostException, is java.net.ConnectException -> FsErrorKind.NETWORK
        is javax.net.ssl.SSLException -> FsErrorKind.NETWORK
        else -> fallback
    }
    return FsError(kind, message ?: "")
}
