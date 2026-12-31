package com.cctomato.tv.data.store

import android.content.Context
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.model.SourceFactory
import com.cctomato.tv.model.SourceType
import com.cctomato.tv.util.BusKeys
import com.cctomato.tv.util.EventBus
import com.cctomato.tv.util.Logger
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken

/**
 * 存储来源配置。来源元数据存 SharedPreferences(JSON)，密码存 SecretStore（Keystore 加密）。
 * 行为对齐鸿蒙 SourceStore.ets：save 替换/新增、duplicate 复制到原项之后、remove 清理凭据。
 */
class SourceStore {
    private val gson = Gson()
    private var prefs: android.content.SharedPreferences? = null
    private val items = ArrayList<FileSource>()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tomato_sources", Context.MODE_PRIVATE)
        reload()
        dropBuiltin()
    }

    fun reload() {
        items.clear()
        val raw = prefs?.getString("sources_json", "") ?: ""
        if (raw.isEmpty()) return
        try {
            val list: List<FileSource> = gson.fromJson(raw, object : TypeToken<List<FileSource>>() {}.type)
            for (item in list) items.add(normalize(item))
        } catch (err: Exception) {
            Logger.error("SourceStore", "读取来源失败", err)
            items.clear()
        }
    }

    private fun normalize(item: FileSource): FileSource {
        val type = item.type
        return FileSource(
            id = item.id.ifEmpty { SourceFactory.newId() },
            type = type,
            name = item.name,
            localUri = item.localUri,
            url = item.url,
            host = item.host,
            port = if (item.port > 0) item.port else SourceFactory.defaultPort(type),
            share = item.share,
            rootPath = item.rootPath,
            domain = item.domain,
            username = item.username,
            password = "",
            secure = item.secure,
            customHeaders = item.customHeaders,
            builtIn = item.builtIn
        )
    }

    /** 不再默认内置应用目录：旧版本写入的内置来源在启动时移除 */
    private fun dropBuiltin() {
        val removed = items.removeAll { it.builtIn || it.id == "builtin_local" }
        if (removed) persist()
    }

    fun list(): List<FileSource> = items.toList()

    fun find(id: String): FileSource? = items.firstOrNull { it.id == id }

    fun save(source: FileSource): FileSource {
        val stored = source.copy()
        val password = stored.password
        val clean = stored.copy(password = "")
        val index = items.indexOfFirst { it.id == clean.id }
        if (index >= 0) {
            items[index] = clean
        } else {
            val withId = if (clean.id.isEmpty()) clean.copy(id = SourceFactory.newId()) else clean
            items.add(withId)
            if (password.isNotEmpty()) SecretStore.put(alias(withId.id), password) else SecretStore.remove(alias(withId.id))
            persist()
            EventBus.emit(BusKeys.SOURCES_CHANGED)
            return withId
        }
        if (password.isNotEmpty()) SecretStore.put(alias(clean.id), password) else SecretStore.remove(alias(clean.id))
        persist()
        EventBus.emit(BusKeys.SOURCES_CHANGED)
        return clean
    }

    /** 复制配置：保留全部连接参数与密码，生成新 id 与不重复的名称，放在原项后面 */
    fun duplicate(source: FileSource): FileSource {
        val copy = SourceFactory.duplicate(source)
        val password = passwordOf(source)
        val stored = copy.copy(password = password, name = uniqueCopyName(source.name))
        save(stored)
        moveAfter(stored.id, source.id)
        return stored
    }

    private fun moveAfter(id: String, anchorId: String) {
        val anchor = items.indexOfFirst { it.id == anchorId }
        val current = items.indexOfFirst { it.id == id }
        if (anchor < 0 || current < 0) return
        val item = items.removeAt(current)
        val target = if (current < anchor) anchor else anchor + 1
        items.add(target.coerceIn(0, items.size), item)
        persist()
    }

    private fun uniqueCopyName(base: String): String {
        val trimmed = base.trim().ifEmpty { "存储" }
        var candidate = "$trimmed 副本"
        var index = 2
        while (items.any { it.name == candidate }) {
            candidate = "$trimmed 副本 $index"
            index++
        }
        return candidate
    }

    fun remove(id: String) {
        items.removeAll { it.id == id }
        SecretStore.remove(alias(id))
        persist()
        EventBus.emit(BusKeys.SOURCES_CHANGED)
    }

    fun passwordOf(source: FileSource): String {
        if (source.password.isNotEmpty()) return source.password
        return SecretStore.get(alias(source.id))
    }

    private fun persist() {
        try {
            prefs?.edit()?.putString("sources_json", gson.toJson(items))?.apply()
        } catch (err: Exception) {
            Logger.error("SourceStore", "保存来源失败", err)
        }
    }

    private fun alias(id: String): String = "source_password_$id"
}
