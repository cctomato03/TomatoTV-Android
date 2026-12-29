package com.cctomato.tv.ui

import android.net.Uri
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.model.SourceType

/** 页面路由与参数（Navigation Compose 字符串路由，参数统一 URL 编码） */
object Routes {
    const val LIBRARY = "library"
    const val STREAM = "stream"
    const val IPTV = "iptv"
    const val SETTINGS = "settings"

    const val BROWSE = "browse"
    const val SOURCE_EDIT = "sourceEdit"
    const val TEXT_PREVIEW = "textPreview"
    const val DOC_PREVIEW = "docPreview"
    const val FILE_INFO = "fileInfo"
    const val IMAGE_VIEWER = "imageViewer"
    const val VIDEO = "video"
    const val AUDIO = "audio"
    const val CACHE = "cache"

    fun browse(sourceId: String, path: String = "/"): String =
        "browse?sourceId=${enc(sourceId)}&path=${enc(path)}"

    fun sourceEdit(sourceId: String = "", type: SourceType = SourceType.WEBDAV, isNew: Boolean = true): String =
        "sourceEdit?sourceId=${enc(sourceId)}&type=${type.name}&isNew=$isNew"

    fun textPreview(sourceId: String, path: String, name: String, size: Long): String =
        "textPreview?sourceId=${enc(sourceId)}&path=${enc(path)}&name=${enc(name)}&size=$size"

    fun docPreview(sourceId: String, path: String, name: String, kind: PreviewKind, size: Long): String =
        "docPreview?sourceId=${enc(sourceId)}&path=${enc(path)}&name=${enc(name)}&kind=${kind.name}&size=$size"

    fun fileInfo(sourceId: String, path: String, name: String, size: Long): String =
        "fileInfo?sourceId=${enc(sourceId)}&path=${enc(path)}&name=${enc(name)}&size=$size"

    fun imageViewer(sourceId: String, path: String, name: String, size: Long): String =
        "imageViewer?sourceId=${enc(sourceId)}&path=${enc(path)}&name=${enc(name)}&size=$size"

    fun video(
        sourceId: String, path: String, name: String, size: Long,
        streamUrl: String = "", hideToolbar: Boolean = false, iptv: Boolean = false, pickedLocal: Boolean = false
    ): String =
        "video?sourceId=${enc(sourceId)}&path=${enc(path)}&name=${enc(name)}&size=$size" +
            "&streamUrl=${enc(streamUrl)}&hideToolbar=$hideToolbar&iptv=$iptv&pickedLocal=$pickedLocal"

    fun audio(sourceId: String, path: String, name: String, size: Long): String =
        "audio?sourceId=${enc(sourceId)}&path=${enc(path)}&name=${enc(name)}&size=$size"

    fun enc(value: String): String = Uri.encode(value)
}

/** 二级页面通用参数 */
data class DocParams(
    val sourceId: String = "",
    val path: String = "",
    val name: String = "",
    val kind: PreviewKind = PreviewKind.OTHER,
    val size: Long = 0
)

data class MediaParams(
    val sourceId: String = "",
    val path: String = "",
    val name: String = "",
    val kind: PreviewKind = PreviewKind.OTHER,
    val size: Long = 0,
    val streamUrl: String = "",
    val hideToolbar: Boolean = false,
    val iptv: Boolean = false,
    val pickedLocal: Boolean = false
)

data class SourceEditParams(
    val sourceId: String = "",
    val type: SourceType = SourceType.WEBDAV,
    val isNew: Boolean = true
)
