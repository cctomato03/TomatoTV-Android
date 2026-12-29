package com.cctomato.tv.data.fs

import java.net.URLDecoder

/** WebDAV 207 Multi-Status 中的单条记录 */
data class DavItem(
    val href: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long
)

/**
 * WebDAV 207 Multi-Status 解析器（不依赖 DOM，按命名空间前缀归一后正则解析）。
 * 与 HarmonyOS 版 WebDavXml.ets 的规则保持一致。
 */
object WebDavXml {
    private fun stripPrefixes(text: String): String {
        return Regex("<(/?)[A-Za-z0-9_.-]+:").replace(text) { m -> "<${m.groupValues[1]}" }
    }

    private fun pick(pattern: Regex, text: String): String {
        val m = pattern.find(text) ?: return ""
        return m.groupValues.getOrElse(1) { "" }
    }

    fun parse(xmlText: String): List<DavItem> {
        val clean = stripPrefixes(xmlText)
        val items = ArrayList<DavItem>()
        val responseRe = Regex("<response[^>]*>([\\s\\S]*?)</response>", RegexOption.IGNORE_CASE)
        for (match in responseRe.findAll(clean)) {
            val block = match.groupValues[1]
            val href = pick(Regex("<href[^>]*>([\\s\\S]*?)</href>", RegexOption.IGNORE_CASE), block).trim()
            if (href.isEmpty()) continue
            val isDirectory = Regex("<collection\\s*/?>", RegexOption.IGNORE_CASE).containsMatchIn(block) ||
                href.endsWith("/")
            val sizeText = pick(Regex("<getcontentlength>(\\d+)</getcontentlength>", RegexOption.IGNORE_CASE), block)
            val modifiedText = pick(
                Regex("<getlastmodified>([^<]+)</getlastmodified>", RegexOption.IGNORE_CASE), block
            ).trim()
            val size = sizeText.toLongOrNull() ?: 0L
            val modified = if (modifiedText.isNotEmpty()) parseHttpDate(modifiedText) else 0L
            items.add(DavItem(href, nameOfHref(href), isDirectory, size, modified))
        }
        return items
    }

    private fun parseHttpDate(text: String): Long {
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy"
        )
        for (p in patterns) {
            try {
                val fmt = java.text.SimpleDateFormat(p, java.util.Locale.US)
                fmt.timeZone = java.util.TimeZone.getTimeZone("GMT")
                val d = fmt.parse(text)
                if (d != null) return d.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    /** 取 href 的路径部分：href 可能是相对路径，也可能是绝对 URI */
    private fun hrefPath(href: String): String {
        var clean = href.trim()
        val hash = clean.indexOf('#')
        if (hash >= 0) clean = clean.substring(0, hash)
        val query = clean.indexOf('?')
        if (query >= 0) clean = clean.substring(0, query)
        val schemeIndex = clean.indexOf("://")
        if (schemeIndex >= 0) {
            val rest = clean.substring(schemeIndex + 3)
            val slash = rest.indexOf('/')
            clean = if (slash < 0) "/" else rest.substring(slash)
        }
        return clean
    }

    fun decodeSafe(text: String): String {
        return try {
            URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            text
        }
    }

    fun nameOfHref(href: String): String {
        var clean = hrefPath(href)
        if (clean.endsWith("/")) clean = clean.substring(0, clean.length - 1)
        val slash = clean.lastIndexOf('/')
        val tail = if (slash >= 0) clean.substring(slash + 1) else clean
        return decodeSafe(tail)
    }

    fun pathOfHref(href: String): String {
        var clean = hrefPath(href)
        if (clean.endsWith("/")) clean = clean.substring(0, clean.length - 1)
        return decodeSafe(clean)
    }
}
