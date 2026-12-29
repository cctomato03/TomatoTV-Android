package com.cctomato.tv.model

import java.text.Collator
import java.util.Locale

data class FileEntry(
    val name: String = "",
    val path: String = "",
    val isDirectory: Boolean = false,
    val size: Long = 0,
    val lastModified: Long = 0,
    val mimeType: String = "",
    val kind: PreviewKind = PreviewKind.OTHER
)

object FileEntryFactory {
    fun directory(name: String, path: String, lastModified: Long): FileEntry = FileEntry(
        name = name, path = path, isDirectory = true,
        mimeType = "inode/directory", lastModified = lastModified, kind = PreviewKind.OTHER
    )

    fun file(name: String, path: String, size: Long, lastModified: Long, mimeHint: String): FileEntry {
        val kind = FileKinds.kindOf(name)
        val mime = if (mimeHint.isNotEmpty() && mimeHint != "application/octet-stream") {
            mimeHint
        } else {
            FileKinds.mimeOfKind(kind, name)
        }
        return FileEntry(
            name = name, path = path, isDirectory = false,
            size = size, lastModified = lastModified, mimeType = mime, kind = kind
        )
    }
}

enum class SortMode { NAME_ASC, NAME_DESC, SIZE_ASC, SIZE_DESC, DATE_ASC, DATE_DESC;

    companion object {
        fun label(mode: SortMode): String = when (mode) {
            NAME_ASC -> "名称升序"
            NAME_DESC -> "名称降序"
            SIZE_ASC -> "大小升序"
            SIZE_DESC -> "大小降序"
            DATE_ASC -> "时间升序"
            DATE_DESC -> "时间降序"
        }

        fun all(): List<SortMode> = entries.toList()
    }
}

object FileSorter {
    private val collator: Collator = Collator.getInstance(Locale.CHINA)

    /** 目录优先，然后按指定规则排序；中文名按拼音顺序 */
    fun sort(entries: List<FileEntry>, mode: SortMode): List<FileEntry> {
        val copy = entries.toMutableList()
        copy.sortWith { a, b ->
            if (a.isDirectory != b.isDirectory) {
                return@sortWith if (a.isDirectory) -1 else 1
            }
            when (mode) {
                SortMode.NAME_DESC -> -compareName(a.name, b.name)
                SortMode.SIZE_ASC -> a.size.compareTo(b.size)
                SortMode.SIZE_DESC -> b.size.compareTo(a.size)
                SortMode.DATE_ASC -> a.lastModified.compareTo(b.lastModified)
                SortMode.DATE_DESC -> b.lastModified.compareTo(a.lastModified)
                else -> compareName(a.name, b.name)
            }
        }
        return copy
    }

    private fun compareName(a: String, b: String): Int = collator.compare(a, b)
}
