package com.cctomato.tv.util

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** EPG（XMLTV）台标/节目单索引：优先按 tvg-id，其次按频道名匹配 */
class EpgIndex {
    val byId: MutableMap<String, String> = mutableMapOf()
    val byName: MutableMap<String, String> = mutableMapOf()
    /** tvg-id 或频道名 -> 节目列表（当前界面未使用节目单，保持为空） */
    val programs: MutableMap<String, List<EpgProgram>> = mutableMapOf()

    fun iconFor(tvgId: String, name: String): String {
        if (tvgId.isNotEmpty()) {
            byId[tvgId.trim()]?.let { if (it.isNotEmpty()) return it }
        }
        byName[normalize(name)]?.let { if (it.isNotEmpty()) return it }
        // 名称模糊包含匹配（对齐鸿蒙 IptvPage.logoOf）：长度 >= 2 且取最长匹配
        val target = normalize(name)
        if (target.isEmpty()) return ""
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
    private const val MAX_BYTES = 16 * 1024 * 1024
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }
    private val CHANNEL_PATTERN = Regex("<channel\\b([^>]*)>([\\s\\S]*?)</channel>")
    private val ICON_PATTERN = Regex("<icon\\b[^>]*src=\"([^\"]*)\"")
    private val DISPLAY_NAME_PATTERN = Regex("<display-name\\b[^>]*>([^<]*)</display-name>")

    fun empty(): EpgIndex = EpgIndex()

    /** 同步拉取（在 IO 线程调用） */
    fun load(url: String): EpgIndex {
        val result = EpgIndex()
        if (url.isEmpty()) return result
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36")
                .header("Accept", "application/xml, text/xml, */*")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return result
                val xml = response.body?.string().orEmpty()
                if (xml.isEmpty()) return result
                parse(xml.substring(0, minOf(xml.length, MAX_BYTES)), result)
            }
        } catch (e: Exception) {
            Logger.warn("EpgRepository", "读取 EPG 失败: ${e.message}")
        }
        return result
    }

    /**
     * 只解析 <channel> 台标（对齐鸿蒙 EpgRepository：界面只用台标）。
     *
     * EPG 体积可达数 MB、包含数万条 <programme>；逐条解析在 Android 的正则实现上非常慢，
     * 且这些节目单当前没有任何界面使用，因此跳过 <programme>，只做轻量的频道台标索引。
     */
    fun parse(xml: String, result: EpgIndex) {
        for (match in CHANNEL_PATTERN.findAll(xml)) {
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val id = attr(attrs, "id")
            val icon = iconOf(body)
            if (icon.isNotEmpty() && id.isNotEmpty()) {
                result.byId[id.trim()] = icon
            }
            if (icon.isNotEmpty()) {
                for (name in displayNames(body)) {
                    result.byName[EpgIndex.normalize(name)] = icon
                }
            }
        }
    }

    private fun attr(attrs: String, name: String): String {
        val match = Regex("$name=\"([^\"]*)\"").find(attrs)
        return match?.groupValues?.get(1) ?: ""
    }

    private fun iconOf(body: String): String {
        val match = ICON_PATTERN.find(body)
        return match?.groupValues?.get(1)?.trim() ?: ""
    }

    private fun displayNames(body: String): List<String> {
        val names = mutableListOf<String>()
        for (match in DISPLAY_NAME_PATTERN.findAll(body)) {
            val name = match.groupValues[1].trim()
            if (name.isNotEmpty()) names.add(name)
        }
        return names
    }
}
