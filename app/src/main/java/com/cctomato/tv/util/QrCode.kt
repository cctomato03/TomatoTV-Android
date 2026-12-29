package com.cctomato.tv.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** 二维码生成：基于 zxing（替代鸿蒙版自研编码器） */
object QrCode {
    /**
     * 把文本编码成二维码位图。返回 null 表示内容过长/无法编码。
     */
    fun encode(text: String, sizePx: Int): Bitmap? {
        if (text.isEmpty() || sizePx <= 0) {
            return null
        }
        return try {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 1
            )
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            bitmap
        } catch (err: Throwable) {
            Logger.warn("QrCode", "二维码生成失败: ${err.message}")
            null
        }
    }
}
