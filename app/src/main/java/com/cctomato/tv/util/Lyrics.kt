package com.cctomato.tv.util

import android.util.Log
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class LyricLine(val timeMs: Long, val text: String)

/**
 * 在线歌词：LRCLIB 搜索优先（同步歌词），失败再用网易云兜底。
 * 移植自 HarmonyOS 版 LyricsRepository。
 */
object LyricsRepository {
    private const val LRCLIB_ENDPOINT = "https://lrclib.net/api/search"
    private const val NETEASE_SEARCH = "https://music.163.com/api/search/get/web"
    private const val NETEASE_LYRIC = "https://music.163.com/api/song/lyric"
    private const val UA = "FanQieTV/1.0 (Android)"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private data class LrcLibResult(val synced: String?, val plain: String?)

    private data class NeSong(val id: Long, val name: String, val artists: List<String>)

    fun search(title: String, artist: String): String? {
        var queryTitle = cleanTitle(title)
        var queryArtist = cleanArtist(artist)
        if (queryTitle.isEmpty()) return null
        // 文件名常见格式为 "歌手 - 歌名"：没有内嵌艺术家时拆开再搜，命中率更高
        if (queryArtist.isEmpty()) {
            val sep = queryTitle.indexOf(" - ")
            if (sep > 0) {
                queryArtist = queryTitle.substring(0, sep).trim()
                queryTitle = queryTitle.substring(sep + 3).trim()
            }
        }
        if (queryTitle.isEmpty()) return null

        val lrclib = searchLrclib(queryTitle, queryArtist)
        if (lrclib.synced != null) return lrclib.synced
        val netease = searchNetease(queryTitle, queryArtist)
        if (netease != null) return netease
        return lrclib.plain
    }

    // ------------------------------------------------------------------
    // 数据清洗与匹配
    // ------------------------------------------------------------------

    fun cleanTitle(title: String): String {
        var value = title.trim()
        if (value.isEmpty()) return ""
        val dot = value.lastIndexOf('.')
        if (dot > 0) {
            val ext = value.substring(dot + 1).lowercase()
            if (listOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "wma", "ape", "dsf", "dff", "opus")
                    .contains(ext)
            ) {
                value = value.substring(0, dot)
            }
        }
        value = value.replace(Regex("^\\s*\\d{1,3}\\s*[.\\-_ ]\\s*"), "")
        value = value.replace("_", " ")
        value = value.replace(Regex("[\\[(（【][^\\])）】]*[\\])）】]"), " ")
        value = value.replace(Regex("\\s+"), " ").trim()
        return value
    }

    fun cleanArtist(artist: String): String {
        var value = artist.trim()
        val lower = value.lowercase()
        if (lower == "未知" || lower == "未知艺术家" || lower == "unknown" ||
            lower == "<unknown>" || lower == "various artists"
        ) {
            return ""
        }
        value = value.replace(Regex("\\s*/\\s*"), " / ")
        value = value.replace(Regex("\\s+"), " ").trim()
        return value
    }

    private fun normalizeForMatch(value: String): String {
        return value.lowercase()
            .replace(Regex("[\\s\\-_.,，。·:：'\"“”‘’!！?？()（）\\[\\]【】]"), "")
    }

    private fun requestText(url: String, headers: Map<String, String>): String {
        return try {
            val builder = Request.Builder().url(url).get()
            for ((k, v) in headers) builder.header(k, v)
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            Log.w("LyricsRepository", "歌词网络请求失败: ${e.message}")
            ""
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // ------------------------------------------------------------------
    // LRCLIB
    // ------------------------------------------------------------------

    private fun searchLrclib(title: String, artist: String): LrcLibResult {
        val empty = LrcLibResult(null, null)
        var url = "$LRCLIB_ENDPOINT?track_name=${enc(title)}"
        if (artist.isNotEmpty()) url += "&artist_name=${enc(artist)}"
        val body = requestText(url, mapOf("User-Agent" to UA, "Accept" to "application/json"))
        if (body.isEmpty()) return empty
        return try {
            val records = JsonParser.parseString(body).asJsonArray
            var synced: String? = null
            var plain: String? = null
            for (el in records) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                if (synced == null) {
                    val s = obj.get("syncedLyrics")
                    if (s != null && !s.isJsonNull && s.asString.isNotEmpty()) synced = s.asString
                }
                if (plain == null) {
                    val p = obj.get("plainLyrics")
                    if (p != null && !p.isJsonNull && p.asString.isNotEmpty()) plain = p.asString
                }
                if (synced != null && plain != null) break
            }
            LrcLibResult(synced, plain)
        } catch (e: Exception) {
            Log.w("LyricsRepository", "LRCLIB 解析失败")
            empty
        }
    }

    // ------------------------------------------------------------------
    // 网易云音乐
    // ------------------------------------------------------------------

    private fun searchNetease(title: String, artist: String): String? {
        val keyword = if (artist.isNotEmpty()) "$title $artist" else title
        val searchUrl = "$NETEASE_SEARCH?csrf_token=&s=${enc(keyword)}&type=1&offset=0&total=true&limit=10"
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36",
            "Referer" to "https://music.163.com/",
            "Accept" to "application/json"
        )
        val body = requestText(searchUrl, headers)
        if (body.isEmpty()) return null
        val songs = ArrayList<NeSong>()
        try {
            val root = JsonParser.parseString(body).asJsonObject
            val result = root.getAsJsonObject("result") ?: return null
            val arr = result.getAsJsonArray("songs") ?: return null
            for (el in arr) {
                val obj = el.asJsonObject
                val id = obj.get("id")?.asLong ?: continue
                val name = obj.get("name")?.asString ?: continue
                val artists = ArrayList<String>()
                val a = obj.getAsJsonArray("artists")
                if (a != null) {
                    for (ae in a) {
                        val n = ae.asJsonObject.get("name")?.asString
                        if (n != null) artists.add(n)
                    }
                }
                songs.add(NeSong(id, name, artists))
            }
        } catch (e: Exception) {
            Log.w("LyricsRepository", "网易云搜索解析失败")
            return null
        }
        val best = pickNeteaseSong(songs, title, artist) ?: return null
        val lyricUrl = "$NETEASE_LYRIC?id=${best.id}&lv=-1&kv=-1&tv=-1"
        val lyricBody = requestText(lyricUrl, headers)
        if (lyricBody.isEmpty()) return null
        return try {
            val root = JsonParser.parseString(lyricBody).asJsonObject
            val lrc = root.getAsJsonObject("lrc")
            val lyric = lrc?.get("lyric")?.asString
            if (!lyric.isNullOrEmpty()) {
                Log.i("LyricsRepository", "网易云歌词命中 ${best.name}")
                lyric
            } else null
        } catch (e: Exception) {
            Log.w("LyricsRepository", "网易云歌词解析失败")
            null
        }
    }

    private fun pickNeteaseSong(songs: List<NeSong>, title: String, artist: String): NeSong? {
        val wantTitle = normalizeForMatch(title)
        val wantArtist = normalizeForMatch(artist)
        var best: NeSong? = null
        var bestScore = 0
        for (song in songs) {
            var score = 0
            val songName = normalizeForMatch(song.name)
            if (songName.isEmpty()) continue
            if (songName == wantTitle) {
                score += 5
            } else if (songName.contains(wantTitle) || wantTitle.contains(songName)) {
                score += 2
            } else {
                continue
            }
            if (song.name.contains("伴奏") || song.name.contains("纯音乐")) score -= 4
            if (wantArtist.isNotEmpty()) {
                for (a in song.artists) {
                    val name = normalizeForMatch(a)
                    if (name == wantArtist) {
                        score += 4
                        break
                    }
                    if (name.contains(wantArtist) || wantArtist.contains(name)) score += 1
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = song
            }
        }
        return if (bestScore > 0) best else null
    }

    // ------------------------------------------------------------------
    // LRC 解析
    // ------------------------------------------------------------------

    /**
     * 解析 LRC 同步歌词：一行可带多个时间戳，按时间排序后返回。
     * 没有时间戳的行 timeMs 记为 -1，便于页面降级为纯文本展示。
     */
    fun parseSynced(lyrics: String?): List<LyricLine> {
        if (lyrics.isNullOrEmpty()) return emptyList()
        val result = ArrayList<LyricLine>()
        for (raw in lyrics.split('\n')) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val text = line.replace(Regex("\\[\\d{1,2}:\\d{2}([.:]\\d{1,3})?]"), "").trim()
            val stamps = parseStamps(line)
            if (stamps.isEmpty()) {
                if (text.isNotEmpty()) result.add(LyricLine(-1, text))
                continue
            }
            if (text.isEmpty()) continue
            for (stamp in stamps) result.add(LyricLine(stamp, text))
        }
        result.sortBy { it.timeMs }
        return result
    }

    private fun parseStamps(line: String): List<Long> {
        val stamps = ArrayList<Long>()
        val pattern = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        for (match in pattern.findAll(line)) {
            val minutes = match.groupValues[1].toLongOrNull() ?: continue
            val seconds = match.groupValues[2].toLongOrNull() ?: continue
            val fraction = match.groupValues[3]
            var fractionMs = 0L
            if (fraction.isNotEmpty()) {
                val value = fraction.toLongOrNull() ?: 0L
                fractionMs = when (fraction.length) {
                    1 -> value * 100
                    2 -> value * 10
                    else -> value
                }
            }
            stamps.add(minutes * 60000 + seconds * 1000 + fractionMs)
        }
        return stamps
    }

    fun isSynced(lines: List<LyricLine>): Boolean = lines.any { it.timeMs >= 0 }

    /** 当前播放位置对应的歌词行下标；找不到返回 -1 */
    fun indexAt(lines: List<LyricLine>, positionMs: Long): Int {
        var found = -1
        var low = 0
        var high = lines.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs >= 0 && lines[mid].timeMs <= positionMs) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    fun plainText(lyrics: String): String {
        if (lyrics.isEmpty()) return ""
        return lyrics.split('\n').map { it.replace(Regex("\\[\\d{2}:\\d{2}(\\.\\d{1,3})?]"), "").trim() }
            .filter { it.isNotEmpty() }.joinToString("\n")
    }
}
