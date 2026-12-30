package com.cctomato.tv.util

import com.cctomato.tv.model.IptvChannel

/** IPTV 播放列表解析：支持 m3u/m3u8 与常见 TXT 频道列表 */
object IptvParser {
    private val SCHEMES = listOf(
        "http://", "https://", "rtsp://", "rtsps://", "rtmp://", "rtmps://", "udp://", "rtp://", "mms://"
    )

    /** 单次解析的频道上限：防止异常/超大播放列表把低内存设备直接打爆 */
    const val MAX_CHANNELS = 100_000

    // 预编译正则，避免解析大列表时每行重复编译（原实现每次调用都会 new Regex）
    private val EPG_URL_RE = Regex("x-tvg-url=\"([^\"]+)\"")
    private val TRAILING_PUNCT_RE = Regex("[,，\\t|]+$")
    private val LOGO_RE = Regex("tvg-logo=\"([^\"]*)\"")
    private val TVG_ID_RE = Regex("tvg-id=\"([^\"]*)\"")
    private val GROUP_RE = Regex("group-title=\"([^\"]*)\"")
    private val TVG_NAME_RE = Regex("tvg-name=\"([^\"]*)\"")

    fun isUrl(value: String): Boolean {
        val lower = value.trim().lowercase()
        return SCHEMES.any { lower.startsWith(it) }
    }

    fun isStreamUrl(value: String): Boolean = isUrl(value)

    /** m3u 头部声明的 EPG 地址（x-tvg-url） */
    fun epgUrl(content: String): String {
        val match = EPG_URL_RE.find(content) ?: return ""
        return match.groupValues[1].trim()
    }

    fun parse(content: String): List<IptvChannel> {
        val result = ArrayList<IptvChannel>()
        if (content.isEmpty()) return result
        // 去重键：分组 + URL（同一流在多个分组下出现时保留，完全重复的条目丢弃）
        val seen = HashSet<String>()
        var pendingName = ""
        var pendingGroup = ""
        var pendingLogo = ""
        var pendingTvgId = ""
        var currentGroup = ""

        fun add(name: String, url: String, group: String, logo: String, tvgId: String) {
            if (result.size >= MAX_CHANNELS) return
            val key = group + '\u0000' + url
            if (!seen.add(key)) return
            result.add(IptvChannel(name = name, url = url, group = group, logo = logo, tvgId = tvgId))
        }

        for (raw in content.lineSequence()) {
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
                    pendingGroup = GROUP_RE.find(line)?.groupValues?.get(1)?.trim() ?: ""
                    pendingLogo = LOGO_RE.find(line)?.groupValues?.get(1)?.trim() ?: ""
                    pendingTvgId = TVG_ID_RE.find(line)?.groupValues?.get(1)?.trim() ?: ""
                }
                continue
            }
            if (isUrl(line)) {
                val name = pendingName.ifEmpty { nameFromUrl(line) }
                val group = pendingGroup.ifEmpty { currentGroup }
                add(name, line, group, pendingLogo, pendingTvgId)
                pendingName = ""
                pendingGroup = ""
                pendingLogo = ""
                pendingTvgId = ""
                continue
            }
            // TXT：频道名,播放地址 / 频道名 播放地址
            val index = urlIndexIn(line)
            if (index > 0) {
                var name = line.substring(0, index).replace(TRAILING_PUNCT_RE, "").trim()
                val url = line.substring(index).trim()
                if (name.isEmpty()) name = nameFromUrl(url)
                add(name, url, currentGroup, "", "")
            }
        }
        return result
    }

    /** 按分组聚合，保持首次出现顺序（直接复用分组内列表，不再额外复制一份） */
    fun group(channels: List<IptvChannel>): List<Pair<String, List<IptvChannel>>> {
        val map = LinkedHashMap<String, MutableList<IptvChannel>>()
        for (channel in channels) {
            val key = channel.group.ifEmpty { "未分类" }
            map.getOrPut(key) { ArrayList() }.add(channel)
        }
        return map.map { it.key to it.value }
    }

    fun nameFromUrl(url: String): String {
        val clean = url.substringBefore('?').trimEnd('/')
        val tail = clean.substringAfterLast('/').ifEmpty { clean }
        return runCatching { java.net.URLDecoder.decode(tail, "UTF-8") }.getOrDefault(tail).ifEmpty { url }
    }

    private fun genreName(line: String): String {
        val index = line.indexOf("#genre#")
        var name = if (index > 0) line.substring(0, index) else ""
        name = name.replace(TRAILING_PUNCT_RE, "").trim()
        return name
    }

    private fun urlIndexIn(line: String): Int {
        var best = -1
        for (scheme in SCHEMES) {
            val index = line.indexOf(scheme, ignoreCase = true)
            if (index >= 0 && (best < 0 || index < best)) best = index
        }
        return best
    }

    /** 取引号外的第一个逗号后的名称（频道名本身可能含逗号） */
    private fun extinfName(line: String): String {
        var inQuotes = false
        var comma = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQuotes = !inQuotes
            else if (c == ',' && !inQuotes) {
                comma = i
                break
            }
        }
        var name = if (comma >= 0) line.substring(comma + 1).trim() else ""
        if (name.isEmpty()) {
            name = TVG_NAME_RE.find(line)?.groupValues?.get(1)?.trim() ?: ""
        }
        return name
    }
}
