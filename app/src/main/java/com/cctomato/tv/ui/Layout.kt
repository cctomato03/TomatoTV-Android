package com.cctomato.tv.ui

/**
 * 断点与布局计算（对齐鸿蒙 Breakpoint.ets）。
 *
 * 手机 < 600dp；平板/折叠 600–840dp；PC/2in1/智慧屏 >= 840dp。
 * 「强制大屏布局」只在宽屏（>=840dp）上升级为 TV，避免手机/窄屏被塞进 5 列网格。
 */
enum class Breakpoint { SM, MD, LG, TV }

object Layout {
    const val LARGE_WIDTH_DP = 840
    const val MEDIUM_WIDTH_DP = 600

    fun ofWidth(widthDp: Int, forceTv: Boolean): Breakpoint {
        if (forceTv && widthDp >= LARGE_WIDTH_DP) return Breakpoint.TV
        return when {
            widthDp >= LARGE_WIDTH_DP -> Breakpoint.LG
            widthDp >= MEDIUM_WIDTH_DP -> Breakpoint.MD
            else -> Breakpoint.SM
        }
    }

    /** 网格列数 */
    fun gridColumns(bp: Breakpoint): Int = when (bp) {
        Breakpoint.TV -> 5
        Breakpoint.LG -> 4
        Breakpoint.MD -> 3
        Breakpoint.SM -> 2
    }

    /** 来源卡片等大卡片的列数（卡片比文件格更大，列数略少） */
    fun cardColumns(bp: Breakpoint): Int = when (bp) {
        Breakpoint.TV -> 3
        Breakpoint.LG, Breakpoint.MD -> 2
        Breakpoint.SM -> 1
    }

    /** 列表模式在多宽屏下改为多列，提升大屏信息密度 */
    fun listLanes(bp: Breakpoint): Int = when (bp) {
        Breakpoint.TV -> 3
        Breakpoint.LG, Breakpoint.MD -> 2
        Breakpoint.SM -> 1
    }

    fun isWide(bp: Breakpoint): Boolean = bp == Breakpoint.LG || bp == Breakpoint.TV

    /** 是否运行在 Android TV / 智慧屏（Configuration.UI_MODE_TYPE_TELEVISION） */
    fun isTelevision(uiMode: Int): Boolean =
        (uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

    /**
     * 遥控器/焦点导航模式：
     * - TV 设备（uiMode=television）无论宽度/设置如何都开启；
     * - 强制大屏布局或宽度达到 TV 断点开启。
     */
    fun focusDriven(bp: Breakpoint, forceTv: Boolean, isTvDevice: Boolean = false): Boolean =
        isTvDevice || forceTv || bp == Breakpoint.TV
}
