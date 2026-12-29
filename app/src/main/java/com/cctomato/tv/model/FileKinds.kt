package com.cctomato.tv.model

/**
 * 文件类型判定。后缀优先，MIME 仅作辅助（对齐鸿蒙 FileKinds.ets）。
 */
enum class PreviewKind { IMAGE, VIDEO, AUDIO, TEXT, PDF, DOCX, XLSX, PPTX, ARCHIVE, OTHER }

object FileKinds {

    private val VIDEO_EXT = setOf(
        "mp4", "mkv", "webm", "avi", "mov", "3gp", "3g2", "m4v", "ts", "m2ts", "mts", "wmv",
        "rmvb", "rm", "flv", "mpg", "mpeg", "m2v", "m1v", "vob", "asf", "ogv", "divx", "f4v", "mxf"
    )

    private val AUDIO_EXT = setOf(
        "mp3", "wav", "flac", "aac", "ogg", "oga", "m4a", "m4b", "opus", "wma", "ape", "alac",
        "aiff", "aif", "amr", "mid", "midi", "mka", "wv"
    )

    private val IMAGE_EXT = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "ico", "jfif"
    )

    private val TEXT_EXT = setOf(
        "txt", "text", "log", "md", "markdown", "json", "json5", "xml", "html", "htm", "xhtml",
        "css", "scss", "sass", "less", "js", "mjs", "cjs", "ts", "tsx", "jsx", "kt", "kts", "java",
        "py", "rb", "go", "rs", "c", "h", "cpp", "cc", "hpp", "cs", "php", "sh", "bash", "zsh",
        "bat", "cmd", "ps1", "yml", "yaml", "toml", "ini", "cfg", "conf", "properties", "groovy",
        "sql", "csv", "tsv", "srt", "vtt", "tex", "diff", "patch", "gitignore", "editorconfig",
        "dockerfile", "makefile", "pro", "env", "lock", "rtf"
    )

    private val ARCHIVE_EXT = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "zst", "tgz", "iso")

    /** 取小写后缀，没有后缀时返回空串 */
    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase()
    }

    fun kindOf(name: String): PreviewKind {
        val ext = extensionOf(name)
        if (ext.isEmpty()) {
            val lower = name.lowercase()
            if (lower == "dockerfile" || lower == "makefile" || lower == ".gitignore" || lower == ".env") {
                return PreviewKind.TEXT
            }
            return PreviewKind.OTHER
        }
        return when {
            ext in VIDEO_EXT -> PreviewKind.VIDEO
            ext in AUDIO_EXT -> PreviewKind.AUDIO
            ext in IMAGE_EXT -> PreviewKind.IMAGE
            ext == "pdf" -> PreviewKind.PDF
            ext == "docx" || ext == "doc" -> PreviewKind.DOCX
            ext == "xlsx" || ext == "xls" || ext == "csvx" -> PreviewKind.XLSX
            ext == "pptx" || ext == "ppt" -> PreviewKind.PPTX
            ext in ARCHIVE_EXT -> PreviewKind.ARCHIVE
            ext in TEXT_EXT -> PreviewKind.TEXT
            else -> PreviewKind.OTHER
        }
    }

    fun mimeOfKind(kind: PreviewKind, name: String): String {
        val ext = extensionOf(name)
        return when (kind) {
            PreviewKind.IMAGE -> when (ext) {
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "bmp" -> "image/bmp"
                else -> "image/jpeg"
            }
            PreviewKind.VIDEO -> when (ext) {
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "ts", "m2ts", "mts" -> "video/mp2t"
                else -> "video/mp4"
            }
            PreviewKind.AUDIO -> when (ext) {
                "flac" -> "audio/flac"
                "wav" -> "audio/wav"
                "ogg", "oga" -> "audio/ogg"
                "m4a", "m4b", "alac" -> "audio/mp4"
                "aac" -> "audio/aac"
                "amr" -> "audio/amr"
                "wma" -> "audio/x-ms-wma"
                "ape" -> "audio/x-ape"
                else -> "audio/mpeg"
            }
            PreviewKind.PDF -> "application/pdf"
            PreviewKind.TEXT -> "text/plain"
            PreviewKind.DOCX ->
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            PreviewKind.XLSX ->
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            PreviewKind.PPTX ->
                "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            PreviewKind.ARCHIVE -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    /** 是否为需要进入独立播放页的媒体类型 */
    fun isMedia(kind: PreviewKind): Boolean =
        kind == PreviewKind.VIDEO || kind == PreviewKind.AUDIO

    /** 无扩展名但按文件名判定为文本的特殊文件 */
    fun isSpecialTextFile(name: String): Boolean {
        val lower = name.lowercase()
        return lower == "dockerfile" || lower == "makefile" || lower == ".gitignore" || lower == ".env"
    }
}
