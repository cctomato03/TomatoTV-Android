package com.cctomato.tv.model

import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SourceType { LOCAL, WEBDAV, SMB, FTP }

data class FileSource(
    val id: String = "",
    val type: SourceType = SourceType.LOCAL,
    val name: String = "",
    val localUri: String = "",
    val url: String = "",
    val host: String = "",
    val port: Int = 0,
    val share: String = "",
    val rootPath: String = "",
    val domain: String = "",
    val username: String = "",
    val password: String = "",
    val secure: Boolean = false,
    /** 自定义 HTTP 请求头（多行 "名称: 值"，仅 WebDAV 的 HTTP 请求实际使用） */
    val customHeaders: String = "",
    val builtIn: Boolean = false
)

object SourceFactory {

    fun blank(type: SourceType): FileSource = FileSource(
        type = type,
        secure = type == SourceType.WEBDAV || type == SourceType.SMB
    )

    fun defaultPort(type: SourceType): Int = when (type) {
        SourceType.SMB -> 445
        SourceType.FTP -> 21
        else -> 0
    }

    fun newId(): String = "src_${System.currentTimeMillis()}_${(0..999999).random()}"

    fun allTypes(): List<SourceType> = listOf(SourceType.LOCAL, SourceType.WEBDAV, SourceType.SMB, SourceType.FTP)

    fun displayAddress(source: FileSource): String = when (source.type) {
        SourceType.LOCAL ->
            if (source.localUri.isNotEmpty()) SourceUrl.tailOfUri(source.localUri) else "未选择目录"
        SourceType.WEBDAV -> source.url
        SourceType.SMB -> {
            val share = if (source.share.isNotEmpty()) "/${source.share}" else ""
            val root = if (source.rootPath.isNotEmpty()) "/${SourceUrl.trimSlashes(source.rootPath)}" else ""
            "smb://${source.host}:${source.port}$share$root"
        }
        SourceType.FTP -> {
            val scheme = if (source.secure) "ftps" else "ftp"
            val root = if (source.rootPath.isNotEmpty()) "/${SourceUrl.trimSlashes(source.rootPath)}" else ""
            "$scheme://${source.host}:${source.port}$root"
        }
    }

    fun typeLabel(type: SourceType): String = when (type) {
        SourceType.LOCAL -> "本机"
        SourceType.WEBDAV -> "WebDAV"
        SourceType.SMB -> "SMB"
        SourceType.FTP -> "FTP"
    }

    fun copy(source: FileSource): FileSource = source.copy()

    /** 编辑页保存时的深拷贝并赋新 id（复制来源） */
    fun duplicate(source: FileSource): FileSource =
        source.copy(id = newId(), name = "${source.name} 副本", builtIn = false)
}

object SourceUrl {

    fun trimSlashes(path: String): String {
        var out = path
        while (out.startsWith("/")) out = out.substring(1)
        while (out.endsWith("/")) out = out.substring(0, out.length - 1)
        return out
    }

    /** 只用于展示：取 URI 最后一段作为可读名称 */
    fun tailOfUri(uri: String): String {
        var clean = uri
        val query = clean.indexOf('?')
        if (query > 0) clean = clean.substring(0, query)
        val slash = clean.lastIndexOf('/')
        return if (slash < 0 || slash == clean.length - 1) {
            clean
        } else {
            runCatching { java.net.URLDecoder.decode(clean.substring(slash + 1), "UTF-8") }
                .getOrDefault(clean.substring(slash + 1))
        }
    }

    /** 逐段编码路径，保留分隔符 */
    fun encodePath(path: String): String =
        path.split('/').filter { it.isNotEmpty() }.joinToString("/") { segment ->
            URLEncoder.encode(segment, "UTF-8")
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~")
        }

    fun joinPath(base: String, name: String): String {
        val trimmed = if (base.endsWith("/")) base.substring(0, base.length - 1) else base
        return "$trimmed/$name"
    }

    fun parentOf(path: String): String {
        val trimmed = if (path.endsWith("/") && path.length > 1) path.substring(0, path.length - 1) else path
        val slash = trimmed.lastIndexOf('/')
        return if (slash <= 0) "/" else trimmed.substring(0, slash)
    }

    fun nameOf(path: String): String {
        val trimmed = if (path.endsWith("/") && path.length > 1) path.substring(0, path.length - 1) else path
        val slash = trimmed.lastIndexOf('/')
        val raw = if (slash >= 0) trimmed.substring(slash + 1) else trimmed
        return runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    }

    private fun pad(value: Long): String = if (value < 10) "0$value" else value.toString()

    fun shortTime(timestamp: Long): String {
        val date = Date(timestamp)
        return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(date)
    }
}
