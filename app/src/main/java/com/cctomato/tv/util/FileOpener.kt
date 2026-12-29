package com.cctomato.tv.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileEntryFactory
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 用系统其他应用打开文件（对齐鸿蒙 FileInfoPage/DocPreviewPage.openWithSystem）：
 * - 本机 SAF 来源直接拿 content:// URI；
 * - 其它情况先物化到本地缓存，再经 FileProvider 授予临时读权限；
 * - 返回 true 表示已成功启动系统选择器。
 */
object FileOpener {
    suspend fun openWithSystem(
        context: Context,
        sourceId: String,
        path: String,
        name: String,
        size: Long,
        kind: com.cctomato.tv.model.PreviewKind,
        mime: String = FileKinds.mimeOfKind(kind, name)
    ): Boolean {
        val container = AppContainer.get()
        return try {
            val src: FileSource = container.findSource(sourceId) ?: throw IllegalStateException("来源不存在")
            val entry: FileEntry = FileEntryFactory.file(name, path, size, 0, mime)
            val target: Uri = withContext(Dispatchers.IO) {
                if (src.type == SourceType.LOCAL) {
                    val uriStr = container.repository.localContentUri(src, path)
                    if (uriStr.startsWith("content://")) {
                        Uri.parse(uriStr)
                    } else {
                        val local = container.repository.materializeToPath(src, entry)
                        fileProviderUri(context, local)
                    }
                } else {
                    val local = container.repository.materializeToPath(src, entry)
                    fileProviderUri(context, local)
                }
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(target, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "用其他应用打开"))
            true
        } catch (err: Exception) {
            Logger.warn("FileOpener", "打开文件失败: ${err.message}")
            false
        }
    }

    private fun fileProviderUri(context: Context, localPath: String): Uri {
        val file = File(localPath.removePrefix("file://"))
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}
