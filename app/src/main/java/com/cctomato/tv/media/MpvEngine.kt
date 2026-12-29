package com.cctomato.tv.media

import android.content.Context
import android.view.Surface
import com.cctomato.tv.model.SubtitleIds
import com.cctomato.tv.model.SubtitleKind
import com.cctomato.tv.model.SubtitleOrigin
import com.cctomato.tv.model.SubtitleTrackInfo
import com.cctomato.tv.model.TrackOption
import com.cctomato.tv.util.Logger
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.CopyOnWriteArrayList

/** mpv 播放状态快照（供视频页/音频页观察） */
data class MpvSnapshot(
    val loaded: Boolean = false,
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
    val error: String? = null,
    val ended: Boolean = false
)

/**
 * mpv 播放引擎（libmpv 0.4.1 静态 API，对齐鸿蒙 MpvVideoEngine 的能力）：
 * - 视频：vo=gpu + gpu-context=android，SurfaceView 的 Surface 绑定给 mpv；
 * - 音频：不绑定 Surface，mpv 走 audiotrack/opensles 输出，可后台播放；
 * - 音轨/字幕：mpv 原生 track-list，aid/sid 切换，内嵌与 PGS 图形字幕由 libass 渲染；
 * - 外挂字幕：sub-add（URL 由 MediaStreamServer 提供）；
 * - 倍速：speed；seek：time-pos；结束：eof-reached + MPV_EVENT_END_FILE。
 *
 * 注意：libmpv 0.4.1 的 MPVLib 为进程级静态单例，因此同一时刻只有一个 mpv 实例；
 * 视频页与音频后台共用本对象，进入视频页前需先停止音频后台播放。
 */
object MpvEngine {
    private const val TAG = "MpvEngine"

    private val _state = MutableStateFlow(MpvSnapshot())
    val state: StateFlow<MpvSnapshot> = _state

    private var created = false
    private var surface: Surface? = null
    private var audioOnly = false
    private var currentUrl: String = ""

    /** 外挂字幕：本地代理 URL 列表（用于显示菜单与 sid 映射） */
    private val externalSubtitles = CopyOnWriteArrayList<ExternalSub>()

    data class ExternalSub(val url: String, val label: String, val mpvId: Int = -1)

    private val eventObserver = object : MPVLib.EventObserver {
        override fun eventProperty(property: String) {}
        override fun eventProperty(property: String, value: Long) {
            when (property) {
                "duration" -> _state.value = _state.value.copy(durationMs = value * 1000)
                "aid" -> _state.value = _state.value.copy(selectedAudioId = value.toInt())
                "sid" -> _state.value = _state.value.copy(
                    selectedSubtitleId = if (value <= 0) SubtitleIds.OFF else value.toInt()
                )
            }
        }

        override fun eventProperty(property: String, value: Double) {
            when (property) {
                "time-pos" -> _state.value = _state.value.copy(positionMs = (value * 1000).toLong())
                "duration" -> _state.value = _state.value.copy(durationMs = (value * 1000).toLong())
                "speed" -> _state.value = _state.value.copy(speed = value.toFloat())
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            when (property) {
                "pause" -> _state.value = _state.value.copy(playing = !value)
                "paused-for-cache" -> _state.value = _state.value.copy(buffering = value)
                "eof-reached" -> if (value) _state.value = _state.value.copy(ended = true)
                "core-idle" -> if (!value) _state.value = _state.value.copy(loaded = true)
            }
        }

        override fun eventProperty(property: String, value: String) {
            when (property) {
                "media-title" -> Unit
            }
        }

        override fun event(eventId: Int) {
            when (eventId) {
                MPVLib.MPV_EVENT_FILE_LOADED -> onFileLoaded()
                MPVLib.MPV_EVENT_END_FILE -> onEndFile()
                MPVLib.MPV_EVENT_VIDEO_RECONFIG -> refreshVideoParams()
                MPVLib.MPV_EVENT_PLAYBACK_RESTART -> {
                    if (_state.value.loadingHint()) _state.value = _state.value.copy(loaded = true)
                }
            }
        }
    }

    private fun MpvSnapshot.loadingHint(): Boolean = !loaded

    private val logObserver = object : MPVLib.LogObserver {
        override fun logMessage(prefix: String, level: Int, text: String) {
            if (level <= MPVLib.MPV_LOG_LEVEL_WARN) {
                Logger.warn(TAG, "[$prefix] $text")
            } else {
                Logger.debug(TAG, "[$prefix] $text")
            }
        }
    }

    private fun onFileLoaded() {
        Logger.info(TAG, "文件已加载 url=$currentUrl")
        refreshTracks()
        refreshVideoParams()
        _state.value = _state.value.copy(loaded = true, error = null, ended = false)
        // 读取时长/速度/暂停状态
        MPVLib.getPropertyDouble("duration")?.let { _state.value = _state.value.copy(durationMs = (it * 1000).toLong()) }
        MPVLib.getPropertyBoolean("pause")?.let { _state.value = _state.value.copy(playing = !it) }
    }

    private fun onEndFile() {
        // 0.4.1 的 JNI 不传 end-file 的 reason/error，这里按是否成功加载过判断：
        // 已加载过（FILE_LOADED）后结束按正常播完处理；从未加载成功才判为解码/加载失败。
        val loaded = _state.value.loaded
        val eof = try {
            MPVLib.getPropertyBoolean("eof-reached") == true
        } catch (e: Exception) {
            false
        }
        Logger.info(TAG, "END_FILE loaded=$loaded eofProp=$eof")
        if (loaded) {
            _state.value = _state.value.copy(playing = false, ended = true)
        } else {
            val err = "这个媒体无法解码或格式不受支持"
            _state.value = _state.value.copy(playing = false, error = err)
        }
    }

    private fun refreshVideoParams() {
        try {
            val w = MPVLib.getPropertyInt("width") ?: 0
            val h = MPVLib.getPropertyInt("height") ?: 0
            if (w > 0 && h > 0) {
                _state.value = _state.value.copy(videoWidth = w, videoHeight = h)
            }
        } catch (_: Exception) {
        }
    }

    /** 读取 mpv 的轨道列表，映射成页面的音轨/字幕轨模型 */
    private fun refreshTracks() {
        try {
            val count = MPVLib.getPropertyInt("track-list/count") ?: 0
            val audio = ArrayList<TrackOption>()
            val subs = ArrayList<SubtitleTrackInfo>()
            var selectedAudio = -1
            var selectedSub = SubtitleIds.OFF
            for (i in 0 until count) {
                val type = MPVLib.getPropertyString("track-list/$i/type") ?: continue
                val id = MPVLib.getPropertyInt("track-list/$i/id") ?: continue
                val lang = MPVLib.getPropertyString("track-list/$i/lang") ?: ""
                val title = MPVLib.getPropertyString("track-list/$i/title") ?: ""
                val codec = MPVLib.getPropertyString("track-list/$i/codec") ?: ""
                val selected = MPVLib.getPropertyBoolean("track-list/$i/selected") == true
                when (type) {
                    "audio" -> {
                        val label = buildString {
                            append("音轨 $id")
                            if (codec.isNotEmpty()) append(" · $codec")
                            if (lang.isNotEmpty()) append(" · $lang")
                            if (title.isNotEmpty()) append(" · $title")
                        }
                        audio.add(TrackOption(index = id, label = label, isSubtitle = false, codec = codec))
                        if (selected) selectedAudio = id
                    }
                    "sub" -> {
                        val label = buildString {
                            append("字幕 $id")
                            if (codec.isNotEmpty()) append(" · $codec")
                            if (lang.isNotEmpty()) append(" · $lang")
                            if (title.isNotEmpty()) append(" · $title")
                        }
                        val bitmap = isBitmapCodec(codec)
                        subs.add(
                            SubtitleTrackInfo(
                                id = id, label = label, codec = codec,
                                kind = if (bitmap) SubtitleKind.BITMAP else SubtitleKind.TEXT,
                                origin = SubtitleOrigin.EMBEDDED
                            )
                        )
                        if (selected) selectedSub = id
                    }
                }
            }
            // 外挂字幕
            for ((slot, ext) in externalSubtitles.withIndex()) {
                val id = SubtitleIds.externalId(slot)
                val actual = if (ext.mpvId >= 0) ext.mpvId else id
                subs.add(
                    SubtitleTrackInfo(
                        id = actual,
                        label = "外挂 · ${ext.label}",
                        codec = "external",
                        kind = SubtitleKind.TEXT,
                        origin = SubtitleOrigin.EXTERNAL
                    )
                )
                if (actual == selectedSub) selectedSub = actual
            }
            _state.value = _state.value.copy(
                audioTracks = audio,
                subtitleTracks = subs,
                selectedAudioId = selectedAudio,
                selectedSubtitleId = selectedSub
            )
        } catch (err: Exception) {
            Logger.warn(TAG, "读取轨道失败: ${err.message}")
        }
    }

    private fun isBitmapCodec(codec: String): Boolean {
        val c = codec.lowercase()
        return c.contains("pgs") || c.contains("dvd") || c.contains("dvb") || c.contains("hdmv")
    }

    /** 创建并初始化 mpv（幂等）；重复调用只更新选项不重建 */
    @Synchronized
    fun ensureCreated(context: Context, audioOnly: Boolean) {
        if (created) return
        try {
            MPVLib.create(context.applicationContext)
            MPVLib.setOptionString("vo", if (audioOnly) "null" else "gpu")
            if (!audioOnly) {
                MPVLib.setOptionString("gpu-context", "android")
                MPVLib.setOptionString("opengl-es", "yes")
            }
            MPVLib.setOptionString("hwdec", if (audioOnly) "no" else "auto-safe")
            MPVLib.setOptionString("ao", "audiotrack,opensles")
            MPVLib.setOptionString("audio-set-media-role", "yes")
            MPVLib.setOptionString("demuxer-max-bytes", "134217728")
            MPVLib.setOptionString("demuxer-max-back-bytes", "67108864")
            MPVLib.setOptionString("sub-auto", "fuzzy")
            MPVLib.setOptionString("osc", "no")
            MPVLib.setOptionString("osd-level", "0")
            MPVLib.setOptionString("input-default-bindings", "no")
            MPVLib.setOptionString("input-vo-keyboard", "no")
            MPVLib.setOptionString("keep-open", "no")
            MPVLib.setOptionString("force-seekable", "yes")
            MPVLib.setOptionString("idle", "yes")
            MPVLib.setOptionString("volume", "100")
            MPVLib.init()
            MPVLib.addObserver(eventObserver)
            MPVLib.addLogObserver(logObserver)
            observeProperties()
            created = true
            this.audioOnly = audioOnly
            Logger.info(TAG, "mpv 已初始化 audioOnly=$audioOnly")
            // Surface 可能先于 mpv 初始化就绪（SurfaceView 在首帧前创建）
            surface?.let {
                try {
                    MPVLib.attachSurface(it)
                    Logger.info(TAG, "Surface 已补绑定")
                } catch (err: Exception) {
                    Logger.warn(TAG, "补绑定 Surface 失败: ${err.message}")
                }
            }
        } catch (err: Throwable) {
            Logger.error(TAG, "mpv 初始化失败", err)
            created = false
        }
    }

    private fun observeProperties() {
        MPVLib.observeProperty("time-pos", MPVLib.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("duration", MPVLib.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("pause", MPVLib.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("paused-for-cache", MPVLib.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("speed", MPVLib.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("eof-reached", MPVLib.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("core-idle", MPVLib.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("aid", MPVLib.MPV_FORMAT_INT64)
        MPVLib.observeProperty("sid", MPVLib.MPV_FORMAT_INT64)
        MPVLib.observeProperty("track-list", MPVLib.MPV_FORMAT_NONE)
    }

    fun isCreated(): Boolean = created

    fun bindSurface(s: Surface) {
        surface = s
        if (!created) return
        try {
            MPVLib.attachSurface(s)
            Logger.info(TAG, "Surface 已绑定")
        } catch (err: Exception) {
            Logger.warn(TAG, "绑定 Surface 失败: ${err.message}")
        }
    }

    fun unbindSurface() {
        if (!created) return
        try {
            MPVLib.detachSurface()
        } catch (_: Exception) {
        }
        surface = null
    }

    /** 打开媒体；startMs 为起播位置 */
    fun open(url: String, startMs: Long = 0, audioOnly: Boolean = false) {
        if (!created) return
        currentUrl = url
        this.audioOnly = audioOnly
        externalSubtitles.clear()
        _state.value = MpvSnapshot(loaded = false, playing = false)
        try {
            // mpv 的 start 是 load 选项：必须在 loadfile 之前设置，设置后只作用于下一次加载
            MPVLib.setPropertyString("start", if (startMs > 0) String.format(java.util.Locale.US, "%.3f", startMs / 1000.0) else "none")
            MPVLib.command(arrayOf("loadfile", url, "replace"))
            Logger.info(TAG, "loadfile $url start=${startMs}ms audioOnly=$audioOnly")
        } catch (err: Exception) {
            Logger.error(TAG, "打开媒体失败", err)
            _state.value = _state.value.copy(error = "这个媒体无法解码或格式不受支持")
        }
    }

    fun play() {
        if (!created) return
        try {
            MPVLib.setPropertyBoolean("pause", false)
            _state.value = _state.value.copy(playing = true)
        } catch (_: Exception) {
        }
    }

    fun pause() {
        if (!created) return
        try {
            MPVLib.setPropertyBoolean("pause", true)
            _state.value = _state.value.copy(playing = false)
        } catch (_: Exception) {
        }
    }

    fun togglePause() {
        if (_state.value.playing) pause() else play()
    }

    fun seekTo(ms: Long) {
        if (!created) return
        try {
            MPVLib.command(arrayOf("seek", "${ms / 1000.0}", "absolute"))
            _state.value = _state.value.copy(positionMs = ms, ended = false)
        } catch (_: Exception) {
        }
    }

    fun seekBy(deltaMs: Long) {
        if (!created) return
        try {
            MPVLib.command(arrayOf("seek", "${deltaMs / 1000.0}", "relative"))
        } catch (_: Exception) {
        }
    }

    fun setSpeed(speed: Float) {
        if (!created) return
        try {
            MPVLib.setPropertyDouble("speed", speed.toDouble())
            _state.value = _state.value.copy(speed = speed)
        } catch (_: Exception) {
        }
    }

    fun setVolume(percent: Int) {
        if (!created) return
        try {
            MPVLib.setPropertyDouble("volume", percent.coerceIn(0, 100).toDouble())
        } catch (_: Exception) {
        }
    }

    /** 选择音轨（mpv track id）；-1 表示关闭 */
    fun selectAudio(id: Int) {
        if (!created) return
        try {
            MPVLib.setPropertyString("aid", if (id < 0) "no" else id.toString())
            _state.value = _state.value.copy(selectedAudioId = id)
        } catch (_: Exception) {
        }
    }

    /** 选择字幕（mpv track id）；SubtitleIds.OFF 关闭 */
    fun selectSubtitle(id: Int) {
        if (!created) return
        try {
            if (id == SubtitleIds.OFF) {
                MPVLib.setPropertyString("sid", "no")
                _state.value = _state.value.copy(selectedSubtitleId = SubtitleIds.OFF)
            } else {
                MPVLib.setPropertyString("sid", id.toString())
                _state.value = _state.value.copy(selectedSubtitleId = id)
            }
        } catch (_: Exception) {
        }
    }

    /**
     * 添加外挂字幕（URL 由本机代理提供），并返回 mpv 分配的轨道 id。
     * 之后可通过 selectSubtitle(id) 切换。
     */
    fun addExternalSubtitle(url: String, label: String): Int {
        if (!created) return -1
        return try {
            val before = MPVLib.getPropertyInt("track-list/count") ?: 0
            MPVLib.command(arrayOf("sub-add", url, "auto", label))
            val after = MPVLib.getPropertyInt("track-list/count") ?: 0
            val sid = if (after > before) MPVLib.getPropertyInt("track-list/${after - 1}/id") ?: -1 else -1
            if (sid >= 0) {
                externalSubtitles.add(ExternalSub(url, label, sid))
                refreshTracks()
            }
            sid
        } catch (err: Exception) {
            Logger.warn(TAG, "添加外挂字幕失败: ${err.message}")
            -1
        }
    }

    fun clearExternalSubtitles() {
        externalSubtitles.clear()
    }

    /** 停止并释放 mpv（退出播放页/停止后台播放时调用） */
    @Synchronized
    fun release() {
        if (!created) return
        try {
            MPVLib.removeObserver(eventObserver)
            MPVLib.removeLogObserver(logObserver)
        } catch (_: Exception) {
        }
        try {
            MPVLib.destroy()
        } catch (err: Exception) {
            Logger.warn(TAG, "释放播放器失败: ${err.message}")
        }
        created = false
        surface = null
        currentUrl = ""
        externalSubtitles.clear()
        _state.value = MpvSnapshot()
    }

    fun stop() {
        if (!created) return
        try {
            MPVLib.command(arrayOf("stop"))
        } catch (_: Exception) {
        }
        _state.value = _state.value.copy(playing = false, ended = false)
    }
}
