package com.cctomato.tv.util

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** EPG（XMLTV）台标索引：优先按 tvg-id，其次按频道名匹配 */
class EpgIndex {
    val byId: MutableMap<String, String> = mutableMapOf()
    val byName: MutableMap<String, String> = mutableMapOf()
    /** tvg-id 或频道名 -> 节目列表（当前界面未使用节目单，保持为空） */
    val programs: MutableMap<String, List<EpgProgram>> = mutableMapOf()

    /**
     * iconFor 结果缓存：频道列表滚动时每个可见行都会调用，避免对同一频道重复做
     * 精确查找 + O(N) 模糊包含扫描（大 EPG 下这是列表卡顿的主要原因之一）。
     * 索引构建完成后不再修改，因此缓存无需失效。
     */
    private val iconCache = HashMap<String, String>()

    fun iconFor(tvgId: String, name: String): String {
        val idKey = tvgId.trim()
        val nameKey = name.trim()
        val cacheKey = idKey + '\u0000' + nameKey
        iconCache[cacheKey]?.let { return it }
        val resolved = resolveIcon(idKey, nameKey)
        iconCache[cacheKey] = resolved
        return resolved
    }

    private fun resolveIcon(tvgId: String, name: String): String {
        if (tvgId.isNotEmpty()) {
            byId[tvgId]?.let { if (it.isNotEmpty()) return it }
        }
        val target = normalize(name)
        if (target.isEmpty()) return ""
        byName[target]?.let { if (it.isNotEmpty()) return it }
        // 名称模糊包含匹配（对齐鸿蒙 IptvPage.logoOf）：长度 >= 2 且取最长匹配
        var bestKey = ""
        var bestLogo = ""
        for ((key, logo) in byName) {
            if (key.length >= 2 && logo.isNotEmpty() &&
                (target.contains(key) || key.contains(target)) && key.length > bestKey.length
            ) {
                bestKey = key
                bestLogo = logo
            }
        }
        return bestLogo
    }

    fun programsFor(tvgId: String, name: String): List<EpgProgram> {
        if (tvgId.isNotEmpty()) {
            programs[tvgId.trim()]?.let { if (it.isNotEmpty()) return it }
        }
        val key = displayIndex[name.trim()]
        if (key != null) programs[key]?.let { if (it.isNotEmpty()) return it }
        programs[name.trim()]?.let { if (it.isNotEmpty()) return it }
        return emptyList()
    }

    internal val displayIndex: MutableMap<String, String> = mutableMapOf()

    companion object {
        private val NORMALIZE = Regex("[\\s\\-\\_.,，。·:：'\"“”‘’!！?？()（）\\[\\]【】]")
        fun normalize(value: String): String = value.lowercase().replace(NORMALIZE, "")
    }
}

data class EpgProgram(
    val channel: String,
    val title: String,
    val desc: String,
    val startMs: Long,
    val endMs: Long
)

object EpgRepository {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val MAX_CHANNELS = 20_000

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private val CHANNEL_START = "<channel"
    private val CHANNEL_END = "</channel>"
    private val ID_ATTR_RE = Regex("\\bid=\"([^\"]*)\"")
    private val ICON_PATTERN = Regex("<icon\\b[^>]*src=\"([^\"]*)\"")
    private val DISPLAY_NAME_PATTERN = Regex("<display-name\\b[^>]*>([^<]*)</display-name>")

    /** 最近一次成功加载的 EPG（按 URL 缓存 1 条，返回 IPTV 页时无需重新下载） */
    @Volatile
    private var cachedUrl: String = ""
    @Volatile
    private var cachedIndex: EpgIndex? = null

    fun empty(): EpgIndex = EpgIndex()

    /** 同步拉取（在 IO 线程调用）；[isActive] 返回 false 时尽快停止读取（用于协程取消） */
    fun load(url: String, isActive: () -> Boolean = { true }): EpgIndex {
        if (url.isEmpty()) return EpgIndex()
        cachedIndex?.takeIf { cachedUrl == url }?.let { return it }
        val result = EpgIndex()
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36")
                .header("Accept", "application/xml, text/xml, */*")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return result
                val xml = response.body?.byteStream()?.use { readLimited(it, MAX_BYTES, isActive) }.orEmpty()
                if (xml.isEmpty()) return result
                parse(xml, result)
            }
        } catch (e: Exception) {
            Logger.warn("EpgRepository", "读取 EPG 失败: ${e.message}")
            return result
        }
        if (result.byId.isNotEmpty() || result.byName.isNotEmpty()) {
            cachedUrl = url
            cachedIndex = result
        }
        return result
    }

    /** 边读边截断，避免整包 string + substring 产生两份大字符串；超限/取消时直接停止读取 */
    private fun readLimited(input: java.io.InputStream, limit: Int, isActive: () -> Boolean): String {
        val buffer = ByteArray(16 * 1024)
        val out = java.io.ByteArrayOutputStream(minOf(limit, 256 * 1024))
        var total = 0
        while (total < limit) {
            if (!isActive()) break
            val n = input.read(buffer, 0, minOf(buffer.size, limit - total))
            if (n <= 0) break
            out.write(buffer, 0, n)
            total += n
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * 只解析 <channel> 台标（对齐鸿蒙 EpgRepository：界面只用台标）。
     *
     * EPG 体积可达数 MB、包含数万条 <programme>；逐条解析在 Android 的正则实现上非常慢，
     * 且这些节目单当前没有任何界面使用，因此跳过 <programme>，只做轻量的频道台标索引。
     * 用 indexOf 线性定位 <channel> 块（而不是对整个 XML 跑正则回溯），大文件下更稳更快。
     */
    fun parse(xml: String, result: EpgIndex) {
        var from = 0
        var count = 0
        while (count < MAX_CHANNELS) {
            val start = xml.indexOf(CHANNEL_START, from)
            if (start < 0) break
            // 避免把 <channels> 之类误判为 <channel
            val next = start + CHANNEL_START.length
            val boundary = if (next < xml.length) xml[next] else ' '
            if (boundary != ' ' && boundary != '>' && boundary != '/' && boundary != '\t' && boundary != '\n' && boundary != '\r') {
                from = next
                continue
            }
            val tagEnd = xml.indexOf('>', next)
            if (tagEnd < 0) break
            // 自闭合 <channel .../>（无台标）直接跳过，不能中断后续频道解析
            if (boundary == '/' || (tagEnd > next && xml[tagEnd - 1] == '/')) {
                from = tagEnd + 1
                continue
            }
            val end = xml.indexOf(CHANNEL_END, tagEnd)
            if (end < 0) break
            val attrs = xml.substring(next, tagEnd)
            val body = xml.substring(tagEnd + 1, end)
            val id = ID_ATTR_RE.find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
            val icon = ICON_PATTERN.find(body)?.groupValues?.get(1)?.trim().orEmpty()
            if (icon.isNotEmpty()) {
                if (id.isNotEmpty()) result.byId[id] = icon
                for (name in displayNames(body)) {
                    result.byName[EpgIndex.normalize(name)] = icon
                }
                count++
            }
            from = end + CHANNEL_END.length
        }
    }

    private fun displayNames(body: String): List<String> {
        val names = ArrayList<String>()
        for (match in DISPLAY_NAME_PATTERN.findAll(body)) {
            val name = match.groupValues[1].trim()
            if (name.isNotEmpty()) names.add(name)
        }
        return names
    }
}
