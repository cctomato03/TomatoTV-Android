package com.cctomato.tv.model

interface CategoryProvider

object PlayHistoryScope {
    const val STORAGE = "storage"
    const val IPTV = "iptv"
}

data class PlayHistoryRecord(
    val key: String = "",
    val title: String = "",
    val path: String = "",
    val sourceId: String = "",
    val streamUrl: String = "",
    val hideToolbar: Boolean = false,
    val playedAt: Long = 0
)

data class StreamLink(
    val name: String = "",
    val url: String = "",
    val at: Long = 0
)

data class IptvChannel(
    val name: String = "",
    val url: String = "",
    val group: String = "",
    val logo: String = "",
    val tvgId: String = ""
)

data class IptvGuideGroup(
    val title: String = "",
    val channels: List<IptvChannel> = emptyList()
)
