package com.cctomato.tv.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Fmt {
    private fun pad(value: Long): String = if (value < 10) "0$value" else value.toString()

    fun size(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.size - 1) {
            value /= 1024
            unit++
        }
        return if (value >= 100 || unit == 0) {
            "${value.toLong()} ${units[unit]}"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[unit])
        }
    }

    fun dateTime(ms: Long): String {
        if (ms <= 0) return "--"
        val date = Date(ms)
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(date)
    }

    fun dateOnly(ms: Long): String {
        if (ms <= 0) return "--"
        val date = Date(ms)
        return SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(date)
    }

    /** 毫秒 -> mm:ss 或 h:mm:ss */
    fun duration(ms: Long): String {
        if (ms < 0) return "00:00"
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) "$hours:${pad(minutes)}:${pad(seconds)}" else "${pad(minutes)}:${pad(seconds)}"
    }

    fun percent(position: Long, total: Long): Float {
        if (total <= 0) return 0f
        return (position.toFloat() / total.toFloat() * 100f).coerceIn(0f, 100f)
    }
}
