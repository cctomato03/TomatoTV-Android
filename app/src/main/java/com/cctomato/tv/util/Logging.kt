package com.cctomato.tv.util

import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 日志脱敏工具：不打印密码、token、完整敏感 URL */
object Logger {
    private const val TAG = "TomatoTV"

    fun redact(text: String): String {
        var out = text
        out = Regex("(?i)(password|passwd|pwd|token|secret|authorization)=([^&\\s]+)").replace(out, "$1=***")
        out = Regex("(?i)(Authorization:\\s*(Basic|Bearer)\\s+)([A-Za-z0-9+/=._-]+)").replace(out, "$1***")
        out = Regex("(?i)(Authorization:\\s*)([^\\r\\n]+)").replace(out, "$1***")
        out = Regex("(https?://)([^/@\\s]+)@").replace(out, "$1***@")
        return out
    }

    fun info(tag: String, message: String) {
        Log.i("$TAG/$tag", redact(message))
    }

    fun debug(tag: String, message: String) {
        Log.d("$TAG/$tag", redact(message))
    }

    fun warn(tag: String, message: String) {
        Log.w("$TAG/$tag", redact(message))
    }

    fun error(tag: String, message: String, err: Throwable? = null) {
        if (err != null) {
            Log.e("$TAG/$tag", redact(message), err)
        } else {
            Log.e("$TAG/$tag", redact(message))
        }
    }
}

object BusKeys {
    const val SOURCES_CHANGED = "sources_changed"
    const val SETTINGS_CHANGED = "settings_changed"
    const val CACHE_CHANGED = "cache_changed"
    const val TAB_CHANGED = "tab_changed"
    const val PLAY_HISTORY_CHANGED = "play_history_changed"
    const val STREAM_HISTORY_CHANGED = "stream_history_changed"
    const val IPTV_CHANGED = "iptv_changed"
}

/** 极简事件总线：跨页面通知（例如来源变更后首页刷新） */
object EventBus {
    private val flow = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events = flow.asSharedFlow()

    fun emit(key: String) {
        flow.tryEmit(key)
    }
}
