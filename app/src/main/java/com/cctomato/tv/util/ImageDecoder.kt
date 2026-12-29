package com.cctomato.tv.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.InputStream

/**
 * 图片解码工具（对齐鸿蒙 ImageLoader.ets）：
 * - 按最长边采样，避免大图 OOM；
 * - 读取 EXIF 方向并做旋转/镜像校正，竖拍照片不会横着显示；
 * - 支持文件路径与 content:// URI。
 */
object ImageDecoder {

    /** 计算 2 的幂次采样率，使解码后的最长边不超过 [maxEdge] */
    fun sampleSizeFor(width: Int, height: Int, maxEdge: Int): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        while (width / sample > maxEdge || height / sample > maxEdge) sample *= 2
        return sample
    }

    /** EXIF orientation -> 需要旋转的角度（0/90/180/270）与是否水平镜像 */
    data class OrientationTransform(val degrees: Int, val flipHorizontal: Boolean)

    fun transformForOrientation(orientation: Int): OrientationTransform = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> OrientationTransform(90, false)
        ExifInterface.ORIENTATION_ROTATE_180 -> OrientationTransform(180, false)
        ExifInterface.ORIENTATION_ROTATE_270 -> OrientationTransform(270, false)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> OrientationTransform(0, true)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> OrientationTransform(180, true)
        ExifInterface.ORIENTATION_TRANSPOSE -> OrientationTransform(90, true)
        ExifInterface.ORIENTATION_TRANSVERSE -> OrientationTransform(270, true)
        else -> OrientationTransform(0, false)
    }

    /** 应用 EXIF 方向变换；方向正常或位图为空时原样返回 */
    fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val transform = transformForOrientation(orientation)
        if (transform.degrees == 0 && !transform.flipHorizontal) return bitmap
        val matrix = Matrix()
        if (transform.flipHorizontal) matrix.postScale(-1f, 1f)
        if (transform.degrees != 0) matrix.postRotate(transform.degrees.toFloat())
        return try {
            val out = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (out != bitmap) bitmap.recycle()
            out
        } catch (e: Exception) {
            bitmap
        }
    }

    private fun openStream(location: String): InputStream? {
        return if (location.startsWith("content://")) {
            AppContextHolder.context?.contentResolver?.openInputStream(Uri.parse(location))
        } else {
            try {
                File(location).inputStream()
            } catch (e: Exception) {
                null
            }
        }
    }

    private fun readOrientation(location: String): Int {
        return try {
            openStream(location)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
                ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    /** 解码图片（按最长边 [maxEdge] 采样并做 EXIF 方向校正）；失败返回 null */
    fun decode(location: String, maxEdge: Int): Bitmap? {
        if (location.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (location.startsWith("content://")) {
                openStream(location)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            } else {
                BitmapFactory.decodeFile(location, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxEdge)
            }
            val decoded = if (location.startsWith("content://")) {
                openStream(location)?.use { BitmapFactory.decodeStream(it, null, opts) }
            } else {
                BitmapFactory.decodeFile(location, opts)
            } ?: return null
            applyOrientation(decoded, readOrientation(location))
        } catch (e: Exception) {
            Logger.warn("ImageDecoder", "解码失败: ${e.message}")
            null
        }
    }

    /** 从内存字节解码（用于本机 file:// 无路径场景或测试） */
    fun decodeBytes(bytes: ByteArray, maxEdge: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxEdge)
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (e: Exception) {
            Logger.warn("ImageDecoder", "字节解码失败: ${e.message}")
            null
        }
    }
}

/** 让 util 层拿到 Application Context（由 TomatoApp 初始化） */
object AppContextHolder {
    @Volatile
    var context: android.content.Context? = null

    fun install(ctx: android.content.Context) {
        context = ctx.applicationContext
    }
}
