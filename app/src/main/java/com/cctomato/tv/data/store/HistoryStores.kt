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

/** IPTV 频道存储，对应鸿蒙 IptvStore.ets */
class IptvStore {
    private val gson = Gson()
    private var prefs: android.content.SharedPreferences? = null
    private var items: List<IptvChannel> = emptyList()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tomato_iptv", Context.MODE_PRIVATE)
        reload()
    }

    private fun reload() {
        val raw = prefs?.getString("channels_json", "") ?: ""
        items = if (raw.isEmpty()) emptyList() else try {
            gson.fromJson(raw, object : TypeToken<List<IptvChannel>>() {}.type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun list(): List<IptvChannel> = items.toList()

    fun replaceAll(channels: List<IptvChannel>) {
        items = channels.toList()
        persist()
    }

    fun addMany(channels: List<IptvChannel>) {
        if (channels.isEmpty()) return
        val merged = items.toMutableList()
        for (channel in channels) {
            if (merged.none { it.url == channel.url }) merged.add(channel)
        }
        items = merged
        persist()
    }

    fun clear() {
        items = emptyList()
        persist()
    }

    private fun persist() {
        prefs?.edit()?.putString("channels_json", gson.toJson(items))?.apply()
        EventBus.emit(BusKeys.IPTV_CHANGED)
    }
}
