package com.cctomato.tv.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 随机读接口，供 M2TS PCR 探测使用（只读头尾，不整文件扫描） */
interface ByteReader {
    fun size(): Long
    suspend fun read(position: Long, length: Int): ByteArray
}

/**
 * M2TS / TS 时长探测（对齐鸿蒙版 media/MpegTsDuration.ets）。
 *
 * BDAV 的 .m2ts 使用 192 字节包（4 字节时间戳 + 188 字节 TS），系统元数据常返回 0 时长。
 * 通过 PCR（Program Clock Reference）首尾差值计算时长：
 *   durationMs = (lastPcr - firstPcr) / 27000
 * 只读取头部与尾部若干 MB，5.78GB 级文件也不会全文件扫描。
 */
object MpegTsDuration {
    private const val HEAD_BYTES = 2 * 1024 * 1024
    private val TAIL_WINDOWS = intArrayOf(
        2 * 1024 * 1024, 4 * 1024 * 1024, 8 * 1024 * 1024, 16 * 1024 * 1024
    )
    private const val MIN_DURATION_MS = 1000L
    private const val MAX_DURATION_MS = 24L * 60 * 60 * 1000

    /** 返回毫秒；0 表示无法判定 */
    suspend fun probe(reader: ByteReader): Long = withContext(Dispatchers.IO) {
        try {
            val size = reader.size()
            if (size <= 0) return@withContext 0L
            val headLength = minOf(HEAD_BYTES.toLong(), size).toInt()
            val head = reader.read(0, headLength)
            val packetSize = detectPacketSize(head)
            if (packetSize == 0) return@withContext 0L
            val firstPcr = firstPcr(head, packetSize)
            if (firstPcr < 0) return@withContext 0L
            var lastStart = -1L
            for (window in TAIL_WINDOWS) {
                val start = if (size > window) size - window else 0L
                if (start == lastStart) continue
                lastStart = start
                val tail = reader.read(start, (size - start).toInt())
                val lastPcr = lastPcr(tail, packetSize)
                if (lastPcr < 0) {
                    if (start == 0L) break
                    continue
                }
                var delta = lastPcr - firstPcr
                if (delta < 0) {
                    delta += 8589934592L * 300 // 2^33 * 300 回绕
                }
                val durationMs = delta / 27000
                if (durationMs in MIN_DURATION_MS..MAX_DURATION_MS) {
                    return@withContext durationMs
                }
                if (start == 0L) break
            }
            0L
        } catch (e: Exception) {
            0L
        }
    }

    /** 188/192 字节包检测：按连续同步字节命中率评分 */
    fun detectPacketSize(data: ByteArray): Int {
        val score188 = scoreSync(data, 188, 0)
        val score192 = scoreSync(data, 192, 4)
        if (score188 == 0 && score192 == 0) return 0
        return if (score188 >= score192) 188 else 192
    }

    private fun scoreSync(data: ByteArray, packetSize: Int, syncOffset: Int): Int {
        var hits = 0
        var checked = 0
        val limit = minOf(data.size, packetSize * 400)
        var pos = syncOffset
        while (pos + packetSize < limit) {
            checked++
            if ((data[pos].toInt() and 0xFF) == 0x47) hits++
            pos += packetSize
        }
        if (checked == 0) return 0
        return if (hits * 100 / checked >= 90) hits else 0
    }

    /** 定位缓冲区内的包同步相位：尾窗读取的起点通常不是包边界 */
    private fun align(data: ByteArray, packetSize: Int): Int {
        val base = if (packetSize == 192) 4 else 0
        val limit = minOf(data.size - 12, base + packetSize - 1)
        var pos = base
        while (pos <= limit) {
            if ((data[pos].toInt() and 0xFF) != 0x47) {
                pos++
                continue
            }
            val next = pos + packetSize
            if (next + 12 <= data.size && (data[next].toInt() and 0xFF) != 0x47) {
                pos++
                continue
            }
            return pos
        }
        return -1
    }

    fun firstPcr(data: ByteArray, packetSize: Int): Long {
        val start = align(data, packetSize)
        if (start < 0) return -1
        var pos = start
        while (pos + 12 <= data.size) {
            if ((data[pos].toInt() and 0xFF) == 0x47) {
                val pcr = pcrAt(data, pos)
                if (pcr >= 0) return pcr
            }
            pos += packetSize
        }
        return -1
    }

    fun lastPcr(data: ByteArray, packetSize: Int): Long {
        val start = align(data, packetSize)
        if (start < 0) return -1
        var found = -1L
        var pos = start
        while (pos + 12 <= data.size) {
            if ((data[pos].toInt() and 0xFF) == 0x47) {
                val pcr = pcrAt(data, pos)
                if (pcr >= 0) found = pcr
            }
            pos += packetSize
        }
        return found
    }

    /** 解析单包中的 PCR（adaptation field, PCR flag 0x10） */
    private fun pcrAt(data: ByteArray, pos: Int): Long {
        val adaptationControl = (data[pos + 3].toInt() shr 4) and 0x03
        if (adaptationControl != 2 && adaptationControl != 3) return -1
        val length = data[pos + 4].toInt() and 0xFF
        if (length < 7) return -1
        val flags = data[pos + 5].toInt() and 0xFF
        if ((flags and 0x10) == 0) return -1
        val p = pos + 6
        val b0 = data[p].toLong() and 0xFF
        val b1 = data[p + 1].toLong() and 0xFF
        val b2 = data[p + 2].toLong() and 0xFF
        val b3 = data[p + 3].toLong() and 0xFF
        val b4 = data[p + 4].toInt() and 0xFF
        val b5 = data[p + 5].toInt() and 0xFF
        val base = b0 * 33554432L + b1 * 131072L + b2 * 512L + b3 * 2L + (b4 shr 7)
        val ext = ((b4 and 0x01) * 256) + b5
        return base * 300 + ext
    }
}
