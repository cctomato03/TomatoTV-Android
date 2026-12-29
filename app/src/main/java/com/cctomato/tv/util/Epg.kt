package com.cctomato.tv.util

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** EPG（XMLTV）台标/节目单索引：优先按 tvg-id，其次按频道名匹配 */
class EpgIndex {
    val byId: MutableMap<String, String> = mutableMapOf()
    val byName: MutableMap<String, String> = mutableMapOf()
    /** tvg-id 或频道名 -> 节目列表 */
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
        fun normalize(value: String): String =
            value.lowercase().replace(Regex("[\\s\\-\\_.,，。·:：'\"“”‘’!！?？()（）\\[\\]【】]"), "")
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

    fun parse(xml: String, result: EpgIndex) {
        val channelPattern = Regex("<channel\\b([^>]*)>([\\s\\S]*?)</channel>")
        for (match in channelPattern.findAll(xml)) {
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

        // 节目单 <programme start="20260101120000 +0800" stop="..." channel="id"><title>..</title><desc>..</desc></programme>
        val progPattern = Regex("<programme\\b([^>]*)>([\\s\\S]*?)</programme>")
        val grouped = mutableMapOf<String, MutableList<EpgProgram>>()
        val channelIndex = mutableMapOf<String, MutableList<String>>()
        for (match in progPattern.findAll(xml)) {
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val channel = attr(attrs, "channel").trim()
            if (channel.isEmpty()) continue
            val title = tagText(body, "title")
            if (title.isEmpty()) continue
            val desc = tagText(body, "desc")
            val startMs = parseXmltvTime(attr(attrs, "start"))
            val endMs = parseXmltvTime(attr(attrs, "stop"))
            grouped.getOrPut(channel) { mutableListOf() }.add(EpgProgram(channel, title, desc, startMs, endMs))
        }
        for (names in displayNamesByChannel(xml)) {
            for (name in names.second) {
                channelIndex.getOrPut(EpgIndex.normalize(name)) { mutableListOf() }.add(names.first)
            }
        }
        for ((channel, list) in grouped) {
            list.sortBy { it.startMs }
            result.programs[channel] = list
            channelIndex[EpgIndex.normalize(channel)]?.add(channel)
            channelIndex[channel]?.add(channel)
        }
        // 频道展示名 -> 对应节目单的索引
        for (match in channelPattern.findAll(xml)) {
            val id = attr(match.groupValues[1], "id").trim()
            if (id.isEmpty()) continue
            val list = result.programs[id] ?: continue
            for (name in displayNames(match.groupValues[2])) {
                result.displayIndex[name] = id
                result.displayIndex[EpgIndex.normalize(name)] = id
                if (!result.programs.containsKey(name)) {
                    result.programs[name] = list
                }
            }
            if (!result.programs.containsKey(id)) {
                result.programs[id] = list
            }
        }
    }

    private fun displayNamesByChannel(xml: String): List<Pair<String, List<String>>> = emptyList()

    private fun attr(attrs: String, name: String): String {
        val match = Regex("$name=\"([^\"]*)\"").find(attrs)
        return match?.groupValues?.get(1) ?: ""
    }

    private fun iconOf(body: String): String {
        val match = Regex("<icon\\b[^>]*src=\"([^\"]*)\"").find(body)
        return match?.groupValues?.get(1)?.trim() ?: ""
    }

    private fun displayNames(body: String): List<String> {
        val names = mutableListOf<String>()
        for (match in Regex("<display-name\\b[^>]*>([^<]*)</display-name>").findAll(body)) {
            val name = match.groupValues[1].trim()
            if (name.isNotEmpty()) names.add(name)
        }
        return names
    }

    private fun tagText(body: String, tag: String): String {
        val match = Regex("<$tag\\b[^>]*>([\\s\\S]*?)</$tag>").find(body)
        return match?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim() ?: ""
    }

    /** XMLTV 时间：yyyyMMddHHmmss [±HHMM] */
    private fun parseXmltvTime(text: String): Long {
        val clean = text.trim()
        if (clean.length < 14) return 0L
        try {
            val digits = clean.substring(0, 14)
            val year = digits.substring(0, 4).toInt()
            val month = digits.substring(4, 6).toInt()
            val day = digits.substring(6, 8).toInt()
            val hour = digits.substring(8, 10).toInt()
            val minute = digits.substring(10, 12).toInt()
            val second = digits.substring(12, 14).toInt()
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            cal.clear()
            cal.set(year, month - 1, day, hour, minute, second)
            var ms = cal.timeInMillis
            // 时区偏移
            val tzMatch = Regex("([+-])(\\d{2})(\\d{2})").find(clean.substring(14))
            if (tzMatch != null) {
                val sign = if (tzMatch.groupValues[1] == "+") 1 else -1
                val hours = tzMatch.groupValues[2].toInt()
                val minutes = tzMatch.groupValues[3].toInt()
                ms -= sign * ((hours * 60L + minutes) * 60_000L)
            }
            return ms
        } catch (e: Exception) {
            return 0L
        }
    }
}
