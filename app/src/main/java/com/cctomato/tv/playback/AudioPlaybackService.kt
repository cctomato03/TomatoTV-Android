package com.cctomato.tv.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import com.cctomato.tv.MainActivity
import com.cctomato.tv.R
import com.cctomato.tv.media.MpvEngine
import com.cctomato.tv.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** 音频页面与后台服务之间的控制回调（由 AudioPlayerScreen 注册） */
object AudioPlaybackController {
    var onPlay: (() -> Unit)? = null
    var onPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onPrevious: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
}

/**
 * 音频后台播放服务（对应鸿蒙 AVSession + ContinuousTask）：
 * - 前台服务（mediaPlayback 类型）+ MediaSessionCompat；
 * - MediaStyle 通知显示标题/封面/上一首/播放暂停/下一首；
 * - 播放控制通过 AudioPlaybackController 回调到当前音频页面（由页面注册）。
 */
class AudioPlaybackService : Service() {
    private lateinit var session: MediaSessionCompat
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastTitle = ""
    private var lastArtist = ""
    private var lastAlbum = ""
    private var lastArt: Bitmap? = null
    private var lastPlaying = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannel()
        session = MediaSessionCompat(this, "TomatoTV").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    AudioPlaybackController.onPlay?.invoke()
                }

                override fun onPause() {
                    AudioPlaybackController.onPause?.invoke()
                }

                override fun onSkipToNext() {
                    AudioPlaybackController.onNext?.invoke()
                }

                override fun onSkipToPrevious() {
                    AudioPlaybackController.onPrevious?.invoke()
                }

                override fun onStop() {
                    AudioPlaybackController.onStop?.invoke()
                }
            })
            isActive = true
        }
        scope.launch {
            MpvEngine.state.collectLatest { state ->
                val changed = lastPlaying != state.playing
                lastPlaying = state.playing
                updatePlaybackState()
                if (changed) {
                    runCatching {
                        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        manager.notify(NOTIFICATION_ID, buildNotification())
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> AudioPlaybackController.onPlay?.invoke()
            ACTION_PAUSE -> AudioPlaybackController.onPause?.invoke()
            ACTION_NEXT -> AudioPlaybackController.onNext?.invoke()
            ACTION_PREVIOUS -> AudioPlaybackController.onPrevious?.invoke()
            ACTION_STOP -> AudioPlaybackController.onStop?.invoke()
        }
        startForegroundIfNeeded()
        return START_NOT_STICKY
    }

    private fun startForegroundIfNeeded() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /** 页面切换曲目时更新元数据与通知 */
    fun updateMetadata(title: String, artist: String, album: String, art: Bitmap?) {
        lastTitle = title
        lastArtist = artist
        lastAlbum = album
        lastArt = art
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, MpvEngine.state.value.durationMs)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art)
                .build()
        )
        updatePlaybackState()
        runCatching {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun updatePlaybackState() {
        val state = if (lastPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_STOP
                )
                .setState(state, MpvEngine.state.value.positionMs, if (lastPlaying) 1f else 0f)
                .build()
        )
    }

    private fun buildNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        fun action(action: String, requestCode: Int): PendingIntent = PendingIntent.getService(
            this, requestCode, Intent(this, AudioPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tomato)
            .setContentTitle(lastTitle.ifEmpty { "番茄TV" })
            .setContentText(listOf(lastArtist, lastAlbum).filter { it.isNotEmpty() }.joinToString(" · "))
            .setLargeIcon(lastArt)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(lastPlaying)
            .addAction(0, "上一首", action(ACTION_PREVIOUS, 1))
            .addAction(0, if (lastPlaying) "暂停" else "播放", action(if (lastPlaying) ACTION_PAUSE else ACTION_PLAY, 2))
            .addAction(0, "下一首", action(ACTION_NEXT, 3))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "音频播放", NotificationManager.IMPORTANCE_LOW).apply {
                description = "音频后台播放控制"
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        try {
            session.isActive = false
            session.release()
        } catch (_: Exception) {
        }
        scope.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "tomato_audio_playback"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_PLAY = "com.cctomato.tv.action.PLAY"
        const val ACTION_PAUSE = "com.cctomato.tv.action.PAUSE"
        const val ACTION_NEXT = "com.cctomato.tv.action.NEXT"
        const val ACTION_PREVIOUS = "com.cctomato.tv.action.PREVIOUS"
        const val ACTION_STOP = "com.cctomato.tv.action.STOP"

        fun start(context: Context) {
            try {
                val intent = Intent(context, AudioPlaybackService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                else context.startService(intent)
            } catch (err: Exception) {
                Logger.warn("AudioPlaybackService", "启动后台服务失败: ${err.message}")
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, AudioPlaybackService::class.java))
            } catch (_: Exception) {
            }
        }

        /** 更新通知元数据（服务未启动时忽略） */
        fun update(context: Context, title: String, artist: String, album: String, art: Bitmap?) {
            val service = instance ?: return
            service.updateMetadata(title, artist, album, art)
        }

        var instance: AudioPlaybackService? = null
            private set
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
