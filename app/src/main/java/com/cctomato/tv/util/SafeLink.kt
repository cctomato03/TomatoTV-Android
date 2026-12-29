package com.cctomato.tv.util

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 作者链接安全策略（规范 §7.9 / §10.6）：
 * 仅 http / https / mailto 走系统打开，其余（file/content/javascript/data 等）一律拒绝。
 */
object SafeLink {
    private val ALLOWED = listOf("http://", "https://", "mailto:")

    fun isSafeUrl(candidate: String): Boolean {
        if (candidate.isEmpty()) return false
        val lower = candidate.lowercase()
        return ALLOWED.any { lower.startsWith(it) && lower.length > it.length }
    }

    /** 从 EXIF/文本里提取首个安全链接，没有则返回空串 */
    fun firstSafeUrl(text: String): String {
        if (text.isEmpty()) return ""
        val tokens = text.split(Regex("[\\s,;()\\[\\]<>\"']+"))
        return tokens.firstOrNull { isSafeUrl(it) } ?: ""
    }

    /** 从任意文本里取第一个像 URL 的片段（不做 scheme 白名单） */
    fun firstUrl(text: String): String {
        if (text.isEmpty()) return ""
        val tokens = text.split(Regex("[\\s,;()\\[\\]<>\"']+"))
        for (token in tokens) {
            val index = token.indexOf("://")
            if (index > 0 && token.length > index + 3) {
                return token
            }
        }
        return ""
    }

    /**
     * 与鸿蒙 SafeLink.firstUrlAnyScheme 一致：除 `scheme://` 外，还接受
     * `mailto:` / `tel:`、`www.` 前缀与裸域名（`example.com/xxx` -> `https://example.com/xxx`）。
     */
    fun firstUrlAnyScheme(text: String): String {
        if (text.isEmpty()) return ""
        val tokens = text.split(Regex("[\\s,;()<>\"'，。；、]+"))
        for (raw in tokens) {
            val token = raw.trim()
            if (token.isEmpty()) continue
            if (token.indexOf("://") > 0) return token
            val lower = token.lowercase()
            if (lower.startsWith("mailto:") || lower.startsWith("tel:")) return token
            if (lower.startsWith("www.")) return "https://$token"
            if (lower.indexOf('.') > 0 && lower.indexOf('@') < 0 && !lower.startsWith(".") &&
                !lower.startsWith("/")
            ) {
                return "https://$token"
            }
        }
        return ""
    }

    /**
     * 不限 scheme：直接交给系统按 URL 分发（图片查看器的"链接"按钮用）。
     * 是否可打开、用哪个应用打开由系统与已安装应用决定。
     */
    fun openUnrestricted(context: Context, url: String): Boolean {
        val target = url.trim()
        if (target.isEmpty()) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (err: Exception) {
            false
        }
    }
}
