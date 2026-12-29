package com.cctomato.tv.util

/** HTTP Range 头解析结果 */
data class RangeSpec(val start: Long, val end: Long, val partial: Boolean, val valid: Boolean)

/**
 * HTTP `Range: bytes=...` 解析（纯逻辑）。
 * 支持 `bytes=a-b`、`bytes=a-`、`bytes=-n`；无法解析时退回整文件。
 */
object RangeHeader {
    private val RANGE_RE = Regex("bytes=(\\d*)-(\\d*)")

    fun whole(size: Long): RangeSpec =
        RangeSpec(0, if (size > 0) size - 1 else 0, false, size >= 0)

    fun parse(header: String, size: Long): RangeSpec {
        if (size <= 0) return RangeSpec(-1, -1, false, false)
        if (header.isEmpty()) return whole(size)
        val match = RANGE_RE.find(header.lowercase()) ?: return whole(size)
        val startText = match.groupValues[1]
        val endText = match.groupValues[2]
        if (startText.isEmpty() && endText.isEmpty()) return whole(size)
        var start: Long
        var end = size - 1
        if (startText.isEmpty()) {
            val suffix = endText.toLongOrNull() ?: return RangeSpec(-1, -1, false, false)
            if (suffix <= 0) return RangeSpec(-1, -1, false, false)
            start = if (suffix >= size) 0 else size - suffix
        } else {
            start = startText.toLongOrNull() ?: return RangeSpec(-1, -1, false, false)
            if (start < 0 || start >= size) return RangeSpec(-1, -1, false, false)
            if (endText.isNotEmpty()) {
                val parsedEnd = endText.toLongOrNull()
                if (parsedEnd != null) end = minOf(parsedEnd, size - 1)
            }
        }
        if (end < start) return RangeSpec(-1, -1, false, false)
        val partial = !(start == 0L && end == size - 1)
        return RangeSpec(start, end, partial, true)
    }
}
