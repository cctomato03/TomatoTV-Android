package com.cctomato.tv.playback

import android.content.Context
import android.graphics.Bitmap
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.media.MediaMetadata
import com.cctomato.tv.media.MpvEngine
import com.cctomato.tv.model.AudioPlayMode
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.util.LyricLine
import com.cctomato.tv.util.LyricsRepository
import com.cctomato.tv.util.ShuffleQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AudioUiState(
    val loading: Boolean = true,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val composer: String = "",
    val genre: String = "",
    val date: String = "",
    val comment: String = "",
    val cover: Bitmap? = null,
    val playlist: List<FileEntry> = emptyList(),
    val index: Int = 0,
    val lyricsRaw: String? = null,
    val lyricLines: List<LyricLine> = emptyList(),
    val lyricsLoading: Boolean = false,
    val error: String? = null,
    val sourceId: String = "",
    val currentPath: String = ""
)

/**
 * 音频播放会话（单例）：持有播放队列、当前曲目、元数据与歌词，由 mpv 播放、由前台服务保活。
 * 页面只是观察者——离开页面后音频继续播放，通知栏/锁屏/耳机按键通过 AudioPlaybackController 控制本会话。
 *
 * 随机播放使用 Fisher-Yates 洗牌队列（不含当前曲），避免 Random 连续命中同一首；
 * 手动切歌/通知栏切歌都走 [next] / [previous]，遵循当前播放模式（对齐鸿蒙 AudioPlayerPage）。
 */
object AudioSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(AudioUiState())
    val ui: StateFlow<AudioUiState> = _ui

    private var token = 0
    private var appContext: Context? = null
    private var endConsumed = false
    private var collecting = false
    private val shuffleQueue = ShuffleQueue()

    fun ensureCollector() {
        if (collecting) return
        collecting = true
        scope.launch {
            MpvEngine.state.collectLatest { state ->
                if (state.ended) {
                    if (!endConsumed) {
                        endConsumed = true
                        autoNext()
                    }
                } else {
                    endConsumed = false
                }
                if (state.error != null) {
                    _ui.value = _ui.value.copy(loading = false, error = state.error)
                }
                if (state.loaded && _ui.value.loading) {
                    _ui.value = _ui.value.copy(loading = false)
                }
            }
        }
    }

    private fun autoNext() {
        val cur = _ui.value
        if (cur.playlist.isEmpty()) return
        when (AppContainer.get().settings().playMode) {
            AudioPlayMode.SINGLE -> {
                // 单曲循环：从头重播当前曲，不重新 open（对齐鸿蒙 engine.replay()）
                MpvEngine.seekTo(0)
                MpvEngine.play()
                endConsumed = false
            }
            AudioPlayMode.SHUFFLE -> scope.launch { playIndex(shuffleQueue.next(cur.index, cur.playlist.size)) }
            else -> scope.launch { playIndex(cur.index + 1) }
        }
    }

    /** 下一首：遵循播放模式（列表/单曲/随机） */
    fun next() {
        val cur = _ui.value
        if (cur.playlist.isEmpty()) return
        val target = when (AppContainer.get().settings().playMode) {
            AudioPlayMode.SHUFFLE -> shuffleQueue.next(cur.index, cur.playlist.size)
            else -> cur.index + 1
        }
        scope.launch { playIndex(target) }
    }

    /** 上一首：顺序上一曲（对齐鸿蒙左方向键/上一首按钮） */
    fun previous() {
        val cur = _ui.value
        if (cur.playlist.isEmpty()) return
        scope.launch { playIndex(cur.index - 1) }
    }

    /** 启动新的播放队列（页面进入且不是同一首正在播放时调用） */
    fun start(context: Context, sourceId: String, playlist: List<FileEntry>, index: Int) {
        appContext = context.applicationContext
        ensureCollector()
        endConsumed = false
        shuffleQueue.clear()
        _ui.value = AudioUiState(
            loading = true, playlist = playlist,
            index = index.coerceIn(0, (playlist.size - 1).coerceAtLeast(0)), sourceId = sourceId
        )
        AudioPlaybackService.start(context)
        bindService()
        scope.launch { playIndex(index) }
    }

    private fun bindService() {
        AudioPlaybackController.onPlay = { MpvEngine.play() }
        AudioPlaybackController.onPause = { MpvEngine.pause() }
        AudioPlaybackController.onNext = { next() }
        AudioPlaybackController.onPrevious = { previous() }
        AudioPlaybackController.onStop = { scope.launch { stop() } }
    }

    fun toggle() {
        MpvEngine.togglePause()
    }

    fun setSpeed(speed: Float) = MpvEngine.setSpeed(speed)

    fun seekTo(ms: Long) = MpvEngine.seekTo(ms)

    suspend fun playIndex(rawIndex: Int) {
        val cur = _ui.value
        if (cur.playlist.isEmpty()) return
        val i = ((rawIndex % cur.playlist.size) + cur.playlist.size) % cur.playlist.size
        val entry = cur.playlist[i]
        token++
        val myToken = token
        // 切歌立即清空旧信息
        _ui.value = cur.copy(
            index = i, loading = true, title = entry.name.substringBeforeLast('.'),
            artist = "", album = "", albumArtist = "", composer = "", genre = "", date = "", comment = "",
            cover = null, lyricsRaw = null, lyricLines = emptyList(),
            lyricsLoading = false, error = null, currentPath = entry.path
        )
        val ctx = appContext ?: return
        try {
            val container = AppContainer.get()
            val src = container.findSource(cur.sourceId) ?: throw IllegalStateException("来源不存在")
            val media = withContext(Dispatchers.IO) { container.repository.playable(src, entry) }
            MpvEngine.open(media.url, audioOnly = true)
            endConsumed = false
            // 元数据与封面
            scope.launch {
                try {
                    // 远程音频：先用 MediaDataSource 随机读标签，避免为了元数据整文件下载
                    val remoteMeta = if (src.type != com.cctomato.tv.model.SourceType.LOCAL) {
                        withContext(Dispatchers.IO) { MediaMetadata.readRemote(src, entry.path, entry.size) }
                    } else null
                    val meta = remoteMeta ?: run {
                        val local = if (media.url.startsWith("file://")) media.url.removePrefix("file://") else {
                            withContext(Dispatchers.IO) { container.repository.materializeToPath(src, entry) }
                        }
                        MediaMetadata.read(local)
                    }
                    if (myToken != token) return@launch
                    val title = meta.title.ifEmpty { entry.name.substringBeforeLast('.') }
                    _ui.value = _ui.value.copy(
                        title = title, artist = meta.artist, album = meta.album, cover = meta.albumArt,
                        albumArtist = meta.albumArtist, composer = meta.composer, genre = meta.genre,
                        date = meta.date, comment = meta.comment
                    )
                    AudioPlaybackService.update(ctx, title, meta.artist, meta.album, meta.albumArt)
                } catch (_: Exception) {
                }
                if (myToken != token) return@launch
                _ui.value = _ui.value.copy(lyricsLoading = true)
                val raw = withContext(Dispatchers.IO) {
                    runCatching { LyricsRepository.search(_ui.value.title, _ui.value.artist) }.getOrNull()
                }
                if (myToken != token) return@launch
                _ui.value = _ui.value.copy(
                    lyricsLoading = false, lyricsRaw = raw, lyricLines = LyricsRepository.parseSynced(raw)
                )
            }
        } catch (e: Exception) {
            if (myToken == token) {
                _ui.value = _ui.value.copy(loading = false, error = e.message?.takeIf { it.isNotBlank() } ?: "无法播放该音频")
            }
        }
    }

    fun pause() = MpvEngine.pause()

    /** 停止播放并释放 mpv（进入视频页/用户停止时调用） */
    fun stop(context: Context? = null) {
        token++
        shuffleQueue.clear()
        try {
            if (MpvEngine.isCreated()) {
                MpvEngine.stop()
                MpvEngine.release()
            }
        } catch (_: Exception) {
        }
        (context ?: appContext)?.let { AudioPlaybackService.stop(it) }
        _ui.value = AudioUiState()
    }
}
