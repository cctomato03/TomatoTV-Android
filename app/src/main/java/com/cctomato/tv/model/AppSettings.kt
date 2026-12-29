package com.cctomato.tv.model

enum class ViewMode { LIST, GRID }

data class AppSettings(
    var settingsVersion: Int = CURRENT_VERSION,
    var viewMode: ViewMode = ViewMode.LIST,
    var sortMode: SortMode = SortMode.NAME_ASC,
    var forceTvLayout: Boolean = false,
    var cacheLimitMb: Int = 512,
    /** 音频播放模式：list / single / shuffle */
    var playMode: String = "list",
    /** IPTV EPG（XMLTV）地址，用于频道台标补充 */
    var epgUrl: String = "",
    /** IPTV 播放列表地址（最近一次添加，设置页输入框回显） */
    var iptvUrl: String = "",
    /** 存储库添加入口的位置：true 左侧，false 右侧 */
    var addButtonLeft: Boolean = false,
    /** 视频播完自动连播同目录下一部 */
    var videoAutoPlayNext: Boolean = true,
    /** 启动时默认模块：library / stream / iptv */
    var defaultTab: String = "library",
    /** 存储库视频播放记录上限，0 表示不记录 */
    var storageHistoryLimit: Int = 50,
    /** IPTV 播放记录上限，0 表示不记录 */
    var iptvHistoryLimit: Int = 50
) {
    companion object {
        const val CURRENT_VERSION = 2
    }
}

object SettingsDefaults {
    /** 平板 / 2in1 / 智慧屏等大屏设备：默认开启大屏焦点布局 */
    fun isLargeScreenDevice(smallestWidthDp: Int): Boolean = smallestWidthDp >= 600

    fun create(largeScreen: Boolean = false): AppSettings =
        AppSettings(forceTvLayout = largeScreen)
}

object SettingsValidation {

    fun validHistoryLimit(limit: Any?): Int {
        val value = when (limit) {
            is Number -> limit.toDouble()
            is String -> limit.toDoubleOrNull() ?: Double.NaN
            else -> Double.NaN
        }
        if (value.isNaN() || value < 0) return 50
        return minOf(300.0, kotlin.math.floor(value)).toInt()
    }

    fun validDefaultTab(tab: String?): String =
        if (tab == "stream" || tab == "iptv" || tab == "library") tab!! else "library"

    fun validPlayMode(mode: String?): String =
        if (mode == "single" || mode == "shuffle" || mode == "list") mode!! else "list"

    fun validSort(mode: SortMode?): SortMode = mode ?: SortMode.NAME_ASC

    fun validSortName(name: String?): SortMode = when (name) {
        "NAME_DESC", "nameDesc" -> SortMode.NAME_DESC
        "SIZE_ASC", "sizeAsc" -> SortMode.SIZE_ASC
        "SIZE_DESC", "sizeDesc" -> SortMode.SIZE_DESC
        "DATE_ASC", "dateAsc" -> SortMode.DATE_ASC
        "DATE_DESC", "dateDesc" -> SortMode.DATE_DESC
        else -> SortMode.NAME_ASC
    }

    fun validViewMode(name: String?): ViewMode =
        if (name == "grid" || name == "GRID") ViewMode.GRID else ViewMode.LIST

    /**
     * 归一化旧版本数据：旧版本设置没有版本号时，大屏设备迁移为默认开启大屏布局；
     * 新版本已保存的值（含用户手动关闭）按原值尊重。
     */
    fun normalize(raw: AppSettings, largeScreen: Boolean): AppSettings {
        val out = SettingsDefaults.create(largeScreen)
        val storedVersion = raw.settingsVersion
        out.settingsVersion = AppSettings.CURRENT_VERSION
        out.viewMode = raw.viewMode
        out.sortMode = validSort(raw.sortMode)
        out.forceTvLayout = if (storedVersion < 2) largeScreen || raw.forceTvLayout else raw.forceTvLayout
        out.cacheLimitMb = if (raw.cacheLimitMb >= 64) raw.cacheLimitMb else 512
        out.playMode = validPlayMode(raw.playMode)
        out.epgUrl = raw.epgUrl
        out.iptvUrl = raw.iptvUrl
        out.addButtonLeft = raw.addButtonLeft
        out.videoAutoPlayNext = raw.videoAutoPlayNext
        out.defaultTab = validDefaultTab(raw.defaultTab)
        out.storageHistoryLimit = validHistoryLimit(raw.storageHistoryLimit)
        out.iptvHistoryLimit = validHistoryLimit(raw.iptvHistoryLimit)
        return out
    }
}
