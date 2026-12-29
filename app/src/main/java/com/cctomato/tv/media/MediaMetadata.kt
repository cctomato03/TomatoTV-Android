package com.cctomato.tv.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.data.fs.FileSystemClient
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 音频元数据：标题/艺术家/专辑/专辑艺术家/作曲/流派/年份/备注/封面 */
data class AudioMetadata(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArt: Bitmap? = null,
    val albumArtist: String = "",
    val composer: String = "",
    val genre: String = "",
    val date: String = "",
    val comment: String = ""
)

/**
 * 远程文件随机读 MediaDataSource（供 MediaMetadataRetriever 读取标签/封面，不整文件下载）。
 * 对齐鸿蒙 AudioEngine.readMetadataFromParts 的流式元数据读取。
 */
class RepositoryMediaDataSource(
    private val client: FileSystemClient,
    private val path: String,
    private val totalSize: Long
) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= totalSize || size <= 0) return -1
        val want = minOf(size.toLong(), totalSize - position).toInt()
        return try {
            val bytes = kotlinx.coroutines.runBlocking { client.readRange(path, position, want) }
            if (bytes.isEmpty()) return -1
            System.arraycopy(bytes, 0, buffer, offset, bytes.size)
            bytes.size
        } catch (err: Exception) {
            Logger.warn("MediaMetadata", "随机读取失败: ${err.message}")
            -1
        }
    }

    override fun getSize(): Long = totalSize

    override fun close() {}
}

/**
 * 读取音频标签与内置封面（对应鸿蒙 AVMetadataExtractor）：
 * 本机 content:// 或缓存文件路径均可；远程文件优先用 MediaDataSource 随机读（不整文件下载），失败再物化到缓存。
 */
object MediaMetadata {
    suspend fun read(location: String): AudioMetadata = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            if (location.startsWith("content://")) {
                retriever.setDataSource(AppContainer.get().appContext, Uri.parse(location))
            } else {
                retriever.setDataSource(location)
            }
            extract(retriever)
        } catch (err: Exception) {
            Logger.warn("MediaMetadata", "读取音频元数据失败: ${err.message}")
            AudioMetadata()
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 远程音频元数据：用 MediaDataSource 只读标签/封面所需片段，避免整文件下载到缓存。
     * 失败时返回 null，由调用方回退到物化缓存再读。
     */
    suspend fun readRemote(source: FileSource, path: String, size: Long): AudioMetadata? = withContext(Dispatchers.IO) {
        val container = AppContainer.get()
        val client: FileSystemClient = try {
            // FileRepository 没有公开 clientFor；这里通过 stat + readRange 走公开接口不适用，
            // 因此用仓库的只读接口构造一个最小 client 适配器。
            RepositoryClientAdapter(container, source)
        } catch (err: Exception) {
            return@withContext null
        }
        var actualSize = size
        if (actualSize <= 0) {
            actualSize = try {
                withContext(Dispatchers.IO) { container.repository.stat(source, path).size }
            } catch (err: Exception) {
                return@withContext null
            }
        }
        if (actualSize <= 0) return@withContext null
        val retriever = MediaMetadataRetriever()
        val ds = RepositoryMediaDataSource(client, path, actualSize)
        return@withContext try {
            retriever.setDataSource(ds)
            extract(retriever)
        } catch (err: Exception) {
            Logger.warn("MediaMetadata", "流式读取音频元数据失败: ${err.message}")
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
            try {
                ds.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun extract(retriever: MediaMetadataRetriever): AudioMetadata {
        val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: ""
        val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: ""
        val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: ""
        val albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: ""
        val composer = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER) ?: ""
        val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE) ?: ""
        val date = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE) ?: ""
        // Android 没有标准 COMMENT 字段，备注留空（对齐鸿蒙时保留字段位置）
        val comment = ""
        var art: Bitmap? = null
        try {
            val bytes = retriever.embeddedPicture
            if (bytes != null && bytes.isNotEmpty()) {
                art = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (_: Exception) {
        }
        return AudioMetadata(
            title.trim(), artist.trim(), album.trim(), art,
            albumArtist.trim(), composer.trim(), genre.trim(), date.trim(), comment.trim()
        )
    }

    /** 读取图片 EXIF 信息 */
    data class ImageMeta(
        val width: Int = 0,
        val height: Int = 0,
        val format: String = "",
        val takenAt: String = "",
        val artist: String = "",
        val copyright: String = "",
        val description: String = "",
        val comment: String = ""
    )

    suspend fun readImage(path: String): ImageMeta = withContext(Dispatchers.IO) {
        try {
            val ctx = AppContainer.get().appContext
            val isContent = path.startsWith("content://")
            fun openStream() = if (isContent) {
                ctx.contentResolver.openInputStream(Uri.parse(path))
            } else {
                java.io.FileInputStream(path)
            }
            val exif = openStream()?.use { ExifInterface(it) }
            var width = 0
            var height = 0
            openStream()?.use { input ->
                val bytes = input.readBytes()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                width = bounds.outWidth
                height = bounds.outHeight
            }
            val ext = if (isContent) {
                ctx.contentResolver.getType(Uri.parse(path))?.substringAfter('/')?.uppercase() ?: "IMAGE"
            } else {
                path.substringAfterLast('.', "").uppercase().ifEmpty { "IMAGE" }
            }
            ImageMeta(
                width = width,
                height = height,
                format = ext,
                takenAt = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif?.getAttribute(ExifInterface.TAG_DATETIME) ?: "",
                artist = exif?.getAttribute(ExifInterface.TAG_ARTIST) ?: "",
                copyright = exif?.getAttribute(ExifInterface.TAG_COPYRIGHT) ?: "",
                description = exif?.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION) ?: "",
                comment = exif?.getAttribute(ExifInterface.TAG_USER_COMMENT) ?: ""
            )
        } catch (err: Exception) {
            Logger.warn("MediaMetadata", "读取图片元数据失败: ${err.message}")
            ImageMeta()
        }
    }
}

/** 把 FileRepository 的公开 readRange 适配成 FileSystemClient，仅供 MediaDataSource 使用 */
private class RepositoryClientAdapter(
    private val container: AppContainer,
    private val source: FileSource
) : FileSystemClient {
    override suspend fun list(path: String) = emptyList<com.cctomato.tv.model.FileEntry>()
    override suspend fun stat(path: String) = container.repository.stat(source, path)
    override suspend fun readRange(path: String, position: Long, length: Int): ByteArray =
        container.repository.readRange(source, path, position, length)
    override suspend fun testConnection() {}
    override suspend fun close() {}
}
