package com.cctomato.tv.data.store

import android.content.Context
import com.cctomato.tv.model.IptvChannel
import com.cctomato.tv.model.PlayHistoryRecord
import com.cctomato.tv.model.PlayHistoryScope
import com.cctomato.tv.model.StreamLink
import com.cctomato.tv.util.BusKeys
import com.cctomato.tv.util.EventBus
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 播放历史（存储库 / IPTV 两个 scope），对应鸿蒙 PlayHistoryStore.ets */
class PlayHistoryStore {
    private val gson = Gson()
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tomato_play_history", Context.MODE_PRIVATE)
    }

    private fun load(key: String): List<PlayHistoryRecord> {
        val raw = prefs?.getString(key, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return try {
            gson.fromJson(raw, object : TypeToken<List<PlayHistoryRecord>>() {}.type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persist(key: String, list: List<PlayHistoryRecord>) {
        prefs?.edit()?.putString(key, gson.toJson(list))?.apply()
        EventBus.emit(BusKeys.PLAY_HISTORY_CHANGED)
    }

    fun list(scope: String): List<PlayHistoryRecord> =
        load(if (scope == PlayHistoryScope.IPTV) "iptv_json" else "storage_json")

    fun add(scope: String, record: PlayHistoryRecord, maxCount: Int) {
        if (maxCount <= 0) return
        val key = if (scope == PlayHistoryScope.IPTV) "iptv_json" else "storage_json"
        val current = load(key)
        val next = ArrayList<PlayHistoryRecord>()
        next.add(record)
        for (item in current) {
            if (item.key != record.key && next.size < maxCount) next.add(item)
        }
        persist(key, next)
    }

    fun remove(scope: String, key: String) {
        val prefKey = if (scope == PlayHistoryScope.IPTV) "iptv_json" else "storage_json"
        persist(prefKey, load(prefKey).filter { it.key != key })
    }

    fun clear(scope: String) {
        val prefKey = if (scope == PlayHistoryScope.IPTV) "iptv_json" else "storage_json"
        persist(prefKey, emptyList())
    }
}

/** 流媒体最近链接（最多 10 条），对应鸿蒙 StreamHistoryStore.ets */
class StreamHistoryStore {
    private val gson = Gson()
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tomato_stream_history", Context.MODE_PRIVATE)
    }

    fun list(): List<StreamLink> {
        val raw = prefs?.getString("links_json", "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return try {
            gson.fromJson(raw, object : TypeToken<List<StreamLink>>() {}.type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(name: String, url: String) {
        val next = ArrayList<StreamLink>()
        next.add(StreamLink(name = name, url = url, at = System.currentTimeMillis()))
        for (item in list()) {
            if (item.url != url) next.add(item)
            if (next.size >= 10) break
        }
        persist(next)
    }

    fun remove(url: String) {
        persist(list().filter { it.url != url })
    }

    private fun persist(list: List<StreamLink>) {
        prefs?.edit()?.putString("links_json", gson.toJson(list))?.apply()
        EventBus.emit(BusKeys.STREAM_HISTORY_CHANGED)
    }
}

/** IPTV 频道内存/持久化状态（供 IPTV 页与视频页共同观察） */
data class IptvState(
    /** 当前频道列表对应的播放列表地址（空表示未加载） */
    val url: String = "",
    /** 当前频道列表对应的 EPG 地址（设置里的 epgUrl 或 m3u 头部 x-tvg-url） */
    val epgUrl: String = "",
    val channels: List<IptvChannel> = emptyList(),
    val groups: List<Pair<String, List<IptvChannel>>> = emptyList(),
    /** 磁盘缓存已读取完成（之后可直接展示缓存，不必联网） */
    val loaded: Boolean = false,
    /** 正在后台刷新（保留旧列表显示） */
    val refreshing: Boolean = false,
    val error: String? = null
)

/**
 * IPTV 频道存储，对应鸿蒙 IptvStore.ets。
 *
 * 大播放列表（数万频道）下 SharedPreferences 的单个大 JSON 会在 Application 启动时
 * 主线程整包解析并常驻内存，既卡启动又容易 OOM；这里改为：
 * - 频道落盘到 filesDir/iptv/playlist.json（JsonWriter/JsonReader 流式读写，不生成超大 String）；
 * - init() 不做任何解析，由页面在 IO/Default 线程调用 ensureLoaded() 懒加载；
 * - 分组结果与频道列表只保留一份，通过 StateFlow 共享给 IPTV 页和视频页。
 */
class IptvStore {
    private val gson = Gson()
    private var dir: java.io.File? = null
    private var legacyPrefs: android.content.SharedPreferences? = null
    private val loadMutex = Mutex()

    private val _state = kotlinx.coroutines.flow.MutableStateFlow(IptvState())
    val state: kotlinx.coroutines.flow.StateFlow<IptvState> = _state

    fun init(context: Context) {
        dir = java.io.File(context.filesDir, "iptv")
        legacyPrefs = context.getSharedPreferences("tomato_iptv", Context.MODE_PRIVATE)
    }

    private fun playlistFile(): java.io.File? = dir?.let { java.io.File(it, "playlist.json") }

    /** 懒加载磁盘缓存（只读一次，可在任意线程调用） */
    suspend fun ensureLoaded() {
        loadMutex.withLock {
            if (_state.value.loaded) return
            val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                readDisk()
            }
            if (loaded != null) {
                val groups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    com.cctomato.tv.util.IptvParser.group(loaded.channels)
                }
                _state.value = IptvState(
                    url = loaded.url,
                    epgUrl = loaded.epgUrl,
                    channels = loaded.channels,
                    groups = groups,
                    loaded = true
                )
            } else {
                _state.value = _state.value.copy(loaded = true)
            }
        }
    }

    private data class DiskPlaylist(val url: String, val channels: List<IptvChannel>, val epgUrl: String = "")

    /** 读磁盘（IO 线程）；文件不存在返回 null；旧版 SharedPreferences 数据自动迁移 */
    private fun readDisk(): DiskPlaylist? {
        val file = playlistFile()
        if (file != null && file.exists() && file.length() > 0) {
            try {
                return file.bufferedReader(Charsets.UTF_8).use { reader ->
                    val json = com.google.gson.stream.JsonReader(reader)
                    var url = ""
                    var epgUrl = ""
                    val channels = ArrayList<IptvChannel>()
                    json.beginObject()
                    while (json.hasNext()) {
                        when (json.nextName()) {
                            "url" -> url = json.nextString()
                            "epgUrl" -> epgUrl = json.nextString()
                            "channels" -> {
                                json.beginArray()
                                while (json.hasNext()) {
                                    if (channels.size >= com.cctomato.tv.util.IptvParser.MAX_CHANNELS) {
                                        json.skipValue()
                                        continue
                                    }
                                    channels.add(readChannel(json))
                                }
                                json.endArray()
                            }
                            else -> json.skipValue()
                        }
                    }
                    json.endObject()
                    DiskPlaylist(url, channels, epgUrl)
                }
            } catch (e: Exception) {
                com.cctomato.tv.util.Logger.warn("IptvStore", "读取本地频道缓存失败: ${e.message}")
            }
        }
        // 旧版本（1.9.0 及之前）把频道存在 SharedPreferences 的 channels_json 中：迁移到文件后清理
        val prefs = legacyPrefs
        val raw = prefs?.getString("channels_json", "") ?: ""
        if (raw.isNotEmpty()) {
            try {
                val type = object : com.google.gson.reflect.TypeToken<List<IptvChannel>>() {}.type
                val list: List<IptvChannel> = gson.fromJson(raw, type) ?: emptyList()
                if (list.isNotEmpty()) {
                    val capped = if (list.size > com.cctomato.tv.util.IptvParser.MAX_CHANNELS) {
                        list.subList(0, com.cctomato.tv.util.IptvParser.MAX_CHANNELS)
                    } else list
                    writeDisk("", capped)
                    prefs?.edit()?.remove("channels_json")?.apply()
                    return DiskPlaylist("", capped)
                }
            } catch (e: Exception) {
                com.cctomato.tv.util.Logger.warn("IptvStore", "迁移旧频道数据失败: ${e.message}")
            }
            prefs?.edit()?.remove("channels_json")?.apply()
        }
        return null
    }

    private fun readChannel(json: com.google.gson.stream.JsonReader): IptvChannel {
        var name = ""
        var url = ""
        var group = ""
        var logo = ""
        var tvgId = ""
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "name" -> name = json.nextString()
                "url" -> url = json.nextString()
                "group" -> group = json.nextString()
                "logo" -> logo = json.nextString()
                "tvgId" -> tvgId = json.nextString()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return IptvChannel(name = name, url = url, group = group, logo = logo, tvgId = tvgId)
    }

    /** 写磁盘（IO 线程）：先写临时文件再原子替换，避免中断产生半截 JSON */
    private fun writeDisk(url: String, channels: List<IptvChannel>, epgUrl: String = "") {
        val baseDir = dir ?: return
        try {
            if (!baseDir.exists()) baseDir.mkdirs()
            val target = java.io.File(baseDir, "playlist.json")
            val tmp = java.io.File(baseDir, "playlist.json.tmp")
            java.io.BufferedWriter(java.io.OutputStreamWriter(java.io.FileOutputStream(tmp), Charsets.UTF_8)).use { writer ->
                val json = com.google.gson.stream.JsonWriter(writer)
                json.beginObject()
                json.name("url").value(url)
                json.name("epgUrl").value(epgUrl)
                json.name("channels").beginArray()
                for (c in channels) {
                    json.beginObject()
                    json.name("name").value(c.name)
                    json.name("url").value(c.url)
                    json.name("group").value(c.group)
                    json.name("logo").value(c.logo)
                    json.name("tvgId").value(c.tvgId)
                    json.endObject()
                }
                json.endArray()
                json.endObject()
                json.flush()
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    com.cctomato.tv.util.Logger.warn("IptvStore", "频道缓存替换失败")
                }
            }
        } catch (e: Exception) {
            com.cctomato.tv.util.Logger.warn("IptvStore", "写入频道缓存失败: ${e.message}")
        }
    }

    /** 用新的播放列表替换全部频道（分组在 Default 线程、落盘在 IO 线程） */
    suspend fun replaceAll(url: String, channels: List<IptvChannel>, epgUrl: String = "") {
        val capped = if (channels.size > com.cctomato.tv.util.IptvParser.MAX_CHANNELS) {
            channels.subList(0, com.cctomato.tv.util.IptvParser.MAX_CHANNELS)
        } else channels
        val groups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.cctomato.tv.util.IptvParser.group(capped)
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            writeDisk(url, capped, epgUrl)
        }
        _state.value = _state.value.copy(
            url = url,
            epgUrl = epgUrl,
            channels = capped,
            groups = groups,
            loaded = true,
            refreshing = false,
            error = null
        )
    }

    /** 刷新状态（loading/error），不改变已有频道列表 */
    fun updateStatus(refreshing: Boolean, error: String? = null) {
        _state.value = _state.value.copy(refreshing = refreshing, error = error)
    }

    suspend fun clear() {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            playlistFile()?.delete()
        }
        _state.value = IptvState(loaded = true)
    }
}
