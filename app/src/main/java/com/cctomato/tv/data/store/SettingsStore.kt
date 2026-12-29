package com.cctomato.tv.data.store

import android.content.Context
import android.content.res.Configuration
import com.cctomato.tv.model.AppSettings
import com.cctomato.tv.model.SettingsDefaults
import com.cctomato.tv.model.SettingsValidation
import com.cctomato.tv.model.SortMode
import com.cctomato.tv.model.ViewMode
import com.cctomato.tv.util.BusKeys
import com.cctomato.tv.util.EventBus
import com.cctomato.tv.util.Logger
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 应用设置持久化（SharedPreferences + JSON），对应鸿蒙 SettingsStore.ets */
class SettingsStore {
    private val gson = Gson()
    private var prefs: android.content.SharedPreferences? = null
    private var current: AppSettings = SettingsDefaults.create(false)
    private var largeScreen: Boolean = false
    private val _revision = MutableStateFlow(0)

    /** 每次保存设置自增：界面可收集它来响应设置变化（对齐鸿蒙 EventBus.SETTINGS_CHANGED） */
    val revision: StateFlow<Int> = _revision

    fun init(context: Context) {
        largeScreen = isLargeScreen(context)
        prefs = context.getSharedPreferences("tomato_settings", Context.MODE_PRIVATE)
        reload()
    }

    private fun isLargeScreen(context: Context): Boolean {
        val sw = context.resources.configuration.smallestScreenWidthDp
        return SettingsDefaults.isLargeScreenDevice(sw)
    }

    fun isLargeScreenDevice(): Boolean = largeScreen

    fun reload() {
        val raw = prefs?.getString("settings_json", "") ?: ""
        if (raw.isEmpty()) {
            current = SettingsDefaults.create(largeScreen)
            return
        }
        try {
            val parsed = gson.fromJson(raw, AppSettings::class.java)
            if (parsed != null) {
                current = SettingsValidation.normalize(parsed, largeScreen)
            }
        } catch (err: Exception) {
            Logger.error("SettingsStore", "读取设置失败", err)
            current = SettingsDefaults.create(largeScreen)
        }
    }

    fun settings(): AppSettings = current

    private fun persist() {
        try {
            prefs?.edit()?.putString("settings_json", gson.toJson(current))?.apply()
        } catch (err: Exception) {
            Logger.error("SettingsStore", "保存设置失败", err)
        }
        EventBus.emit(BusKeys.SETTINGS_CHANGED)
        _revision.value = _revision.value + 1
    }

    fun setViewMode(mode: ViewMode) {
        current.viewMode = mode
        persist()
    }

    fun setSortMode(mode: SortMode) {
        current.sortMode = SettingsValidation.validSort(mode)
        persist()
    }

    fun setForceTvLayout(enabled: Boolean) {
        current.forceTvLayout = enabled
        persist()
    }

    fun setCacheLimitMb(limitMb: Int) {
        current.cacheLimitMb = maxOf(64, limitMb)
        persist()
    }

    fun setPlayMode(mode: String) {
        current.playMode = SettingsValidation.validPlayMode(mode)
        persist()
    }

    fun setEpgUrl(url: String) {
        current.epgUrl = url.trim()
        persist()
    }

    fun setIptvUrl(url: String) {
        current.iptvUrl = url.trim()
        persist()
    }

    fun setAddButtonLeft(left: Boolean) {
        current.addButtonLeft = left
        persist()
    }

    fun setVideoAutoPlayNext(enabled: Boolean) {
        current.videoAutoPlayNext = enabled
        persist()
    }

    fun setDefaultTab(tab: String) {
        current.defaultTab = SettingsValidation.validDefaultTab(tab)
        persist()
    }

    fun setStorageHistoryLimit(limit: Int) {
        current.storageHistoryLimit = SettingsValidation.validHistoryLimit(limit)
        persist()
    }

    fun setIptvHistoryLimit(limit: Int) {
        current.iptvHistoryLimit = SettingsValidation.validHistoryLimit(limit)
        persist()
    }
}
