package com.cctomato.tv.model

import android.graphics.Bitmap

data class TrackOption(
    val index: Int,
    val label: String,
    val isSubtitle: Boolean = false,
    val codec: String = "",
    val supported: Boolean = true
)

object SubtitleKind {
    const val TEXT = "text"
    const val BITMAP = "bitmap"
}

object SubtitleOrigin {
    const val EMBEDDED = "embedded"
    const val EXTERNAL = "external"
}

data class SubtitleTrackInfo(
    val id: Int,
    val label: String,
    val codec: String = "",
    val kind: String = SubtitleKind.TEXT,
    val origin: String = SubtitleOrigin.EMBEDDED,
    val supported: Boolean = true
)

object SubtitleIds {
    const val OFF = -1
    /** 外挂字幕 id 从 -2 开始递减：-2 = 第 0 个外挂文件，-3 = 第 1 个…… */
    const val EXTERNAL_BASE = -2

    fun externalId(slot: Int): Int = EXTERNAL_BASE - slot
    fun isExternal(id: Int): Boolean = id <= EXTERNAL_BASE
    fun externalSlot(id: Int): Int = EXTERNAL_BASE - id
}

data class VideoState(
    val loading: Boolean = true,
    val title: String = "",
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val speed: Float = 1f,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<SubtitleTrackInfo> = emptyList(),
    val selectedAudioId: Int = -1,
    val selectedSubtitleId: Int = SubtitleIds.OFF,
    val notice: String = "",
    val error: String? = null
)

data class PlaylistItem(
    val path: String,
    val name: String,
    val size: Long = 0,
    val kind: PreviewKind = PreviewKind.AUDIO
)

data class AudioState(
    val loading: Boolean = true,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val speed: Float = 1f,
    val playing: Boolean = false,
    val playlist: List<PlaylistItem> = emptyList(),
    val playlistIndex: Int = 0,
    val lyrics: String? = null,
    val lyricsLoading: Boolean = false,
    val lyricsError: String? = null,
    val playbackError: String? = null
)

object PlaybackSpeeds {
    val LIST: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
    fun label(speed: Float): String {
        val text = if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()
        return "${text}x"
    }
}

/** 音频播放模式：列表循环 / 单曲循环 / 随机播放 */
object AudioPlayMode {
    const val LIST = "list"
    const val SINGLE = "single"
    const val SHUFFLE = "shuffle"

    fun next(mode: String): String = when (mode) {
        LIST -> SINGLE
        SINGLE -> SHUFFLE
        else -> LIST
    }

    fun label(mode: String): String = when (mode) {
        SINGLE -> "单曲循环"
        SHUFFLE -> "随机播放"
        else -> "列表循环"
    }
}
