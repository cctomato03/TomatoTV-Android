package com.cctomato.tv.util

import com.cctomato.tv.model.IptvChannel

/** IPTV 播放列表解析：支持 m3u/m3u8 与常见 TXT 频道列表 */
object IptvParser {
    private val SCHEMES = listOf(
        "http://", "https://", "rtsp://", "rtsps://", "rtmp://", "rtmps://", "udp://", "rtp://", "mms://"
    )

    fun isUrl(value: String): Boolean {
        val lower = value.trim().lowercase()
        return SCHEMES.any { lower.startsWith(it) }
    }

    fun isStreamUrl(value: String): Boolean = isUrl(value)

    /** m3u 头部声明的 EPG 地址（x-tvg-url） */
    fun epgUrl(content: String): String {
        val match = Regex("x-tvg-url=\"([^\"]+)\"").find(content) ?: return ""
        return match.groupValues[1].trim()
    }

    fun parse(content: String): List<IptvChannel> {
        val result = mutableListOf<IptvChannel>()
        if (content.isEmpty()) return result
        var pendingName = ""
        var pendingGroup = ""
        var pendingLogo = ""
        var pendingTvgId = ""
        var currentGroup = ""
        for (raw in content.replace("\r", "").split('\n')) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            // TXT 分组行：分类,#genre#（可能以 # 之外的字符开头）
            if (line.contains("#genre#")) {
                currentGroup = genreName(line)
                continue
            }
            if (line.startsWith("#")) {
                if (line.startsWith("#EXTINF")) {
                    pendingName = extinfName(line)
                    pendingGroup = extinfGroup(line)
                    pendingLogo = extinfAttr(line, "tvg-logo")
                    pendingTvgId = extinfAttr(line, "tvg-id")
                } else if (line.contains("#genre#")) {
                    currentGroup = genreName(line)
                }
                continue
            }
            if (isUrl(line)) {
                val name = pendingName.ifEmpty { nameFromUrl(line) }
                val group = pendingGroup.ifEmpty { currentGroup }
                result.add(IptvChannel(name = name, url = line, group = group, logo = pendingLogo, tvgId = pendingTvgId))
                pendingName = ""
                pendingGroup = ""
                pendingLogo = ""
                pendingTvgId = ""
                continue
            }
            // TXT：频道名,播放地址 / 频道名 播放地址
            val index = urlIndexIn(line)
            if (index > 0) {
                var name = line.substring(0, index).replace(Regex("[,，\\t|]+$"), "").trim()
                val url = line.substring(index).trim()
                if (name.isEmpty()) name = nameFromUrl(url)
                result.add(IptvChannel(name = name, url = url, group = currentGroup))
            }
        }
        return result
    }

    /** 按分组聚合，保持首次出现顺序 */
    fun group(channels: List<IptvChannel>): List<Pair<String, List<IptvChannel>>> {
        val map = LinkedHashMap<String, MutableList<IptvChannel>>()
        for (channel in channels) {
            val key = channel.group.ifEmpty { "未分类" }
            map.getOrPut(key) { mutableListOf() }.add(channel)
        }
        return map.map { it.key to it.value.toList() }
    }

    fun nameFromUrl(url: String): String {
        val clean = url.substringBefore('?').trimEnd('/')
        val tail = clean.substringAfterLast('/').ifEmpty { clean }
        return runCatching { java.net.URLDecoder.decode(tail, "UTF-8") }.getOrDefault(tail).ifEmpty { url }
    }

    private fun genreName(line: String): String {
        val index = line.indexOf("#genre#")
        var name = if (index > 0) line.substring(0, index) else ""
        name = name.replace(Regex("[,，\\t|]+$"), "").trim()
        return name
    }

    private fun extinfAttr(line: String, name: String): String {
        val match = Regex("$name=\"([^\"]*)\"").find(line) ?: return ""
        return match.groupValues[1].trim()
    }

    private fun urlIndexIn(line: String): Int {
        val lower = line.lowercase()
        var best = -1
        for (scheme in SCHEMES) {
            val index = lower.indexOf(scheme)
            if (index >= 0 && (best < 0 || index < best)) best = index
        }
        return best
    }

    private fun extinfName(line: String): String {
        val comma = line.lastIndexOf(',')
        var name = if (comma >= 0) line.substring(comma + 1).trim() else ""
        if (name.isEmpty()) {
            val match = Regex("tvg-name=\"([^\"]*)\"").find(line)
            if (match != null) name = match.groupValues[1].trim()
        }
        return name
    }

    private fun extinfGroup(line: String): String = extinfAttr(line, "group-title")
}
