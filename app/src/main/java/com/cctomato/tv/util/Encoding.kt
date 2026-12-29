package com.cctomato.tv.util

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 文本解码结果：内容 + 探测到的编码名 */
data class DecodedText(val text: String, val encoding: String)

/**
 * 文本编码探测：UTF-8 BOM / UTF-16 BOM / 严格 UTF-8 / GBK 回退。
 * 与鸿蒙版行为对齐（UTF-8/UTF-8 BOM/GBK/UTF-16）。
 */
object Encoding {
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val UTF16_LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val UTF16_BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())

    private fun startsWith(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    /** 严格解码：遇到非法字节返回 null */
    private fun decodeStrict(data: ByteArray, offset: Int, charset: Charset): String? {
        return try {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(data, offset, data.size - offset)).toString()
        } catch (e: Exception) {
            null
        }
    }

    fun decode(bytes: ByteArray): DecodedText {
        if (startsWith(bytes, UTF8_BOM)) {
            val text = decodeStrict(bytes, 3, Charsets.UTF_8)
            if (text != null) return DecodedText(text, "UTF-8 BOM")
        }
        if (startsWith(bytes, UTF16_LE_BOM)) {
            val text = decodeStrict(bytes, 2, Charsets.UTF_16LE)
            if (text != null) return DecodedText(text, "UTF-16 LE")
        }
        if (startsWith(bytes, UTF16_BE_BOM)) {
            val text = decodeStrict(bytes, 2, Charsets.UTF_16BE)
            if (text != null) return DecodedText(text, "UTF-16 BE")
        }
        val utf8 = decodeStrict(bytes, 0, Charsets.UTF_8)
        if (utf8 != null) return DecodedText(utf8, "UTF-8")
        // 无 BOM 的 UTF-16：启发式（大量 0 字节）
        if (bytes.size >= 4) {
            var zeroEven = 0
            var zeroOdd = 0
            val sample = minOf(bytes.size, 256)
            for (i in 0 until sample) {
                if (bytes[i] == 0.toByte()) {
                    if (i % 2 == 0) zeroEven++ else zeroOdd++
                }
            }
            if (zeroOdd > sample / 4 && zeroEven == 0) {
                val text = decodeStrict(bytes, 0, Charsets.UTF_16LE)
                if (text != null) return DecodedText(text, "UTF-16 LE")
            }
            if (zeroEven > sample / 4 && zeroOdd == 0) {
                val text = decodeStrict(bytes, 0, Charsets.UTF_16BE)
                if (text != null) return DecodedText(text, "UTF-16 BE")
            }
        }
        val gbk = runCatching { decodeStrict(bytes, 0, Charset.forName("GBK")) }.getOrNull()
        if (gbk != null) return DecodedText(gbk, "GBK")
        return DecodedText(String(bytes, Charsets.ISO_8859_1), "ISO-8859-1")
    }
}
