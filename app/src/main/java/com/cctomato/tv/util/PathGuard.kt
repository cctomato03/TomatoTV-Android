package com.cctomato.tv.util

/** 逻辑路径工具：规范化、越界防护（对齐鸿蒙 PathGuard.ets） */
object PathGuard {
    /** 规范化逻辑路径：统一为以 / 开头、无 . 与 .. 的形式 */
    fun normalize(path: String): String {
        val cleaned = path.replace('\\', '/')
        val stack = ArrayDeque<String>()
        for (part in cleaned.split('/')) {
            when {
                part.isEmpty() || part == "." -> Unit
                part == ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(part)
            }
        }
        return "/" + stack.joinToString("/")
    }

    /** 规范化后的 path 是否仍在 root 之下 */
    fun isUnder(root: String, path: String): Boolean {
        val normalizedRoot = normalize(root)
        val normalizedPath = normalize(path)
        if (normalizedRoot == "/" || normalizedRoot.isEmpty()) return true
        if (normalizedPath == normalizedRoot) return true
        return normalizedPath.startsWith("$normalizedRoot/")
    }

    fun join(base: String, name: String): String {
        val trimmed = if (base.endsWith("/")) base.substring(0, base.length - 1) else base
        return if (trimmed.isEmpty()) "/$name" else "$trimmed/$name"
    }

    fun segments(path: String): List<String> {
        val normalized = normalize(path)
        if (normalized == "/") return emptyList()
        return normalized.substring(1).split('/')
    }

    fun parent(path: String): String {
        val normalized = normalize(path)
        if (normalized == "/") return "/"
        val slash = normalized.lastIndexOf('/')
        return if (slash <= 0) "/" else normalized.substring(0, slash)
    }

    /** 面包屑：只保留相对 root 的部分 */
    fun relativeSegments(root: String, path: String): List<String> {
        val rootSegments = segments(root)
        val pathSegments = segments(path)
        return if (pathSegments.size <= rootSegments.size) emptyList() else pathSegments.drop(rootSegments.size)
    }

    /** 由相对 root 的层级还原绝对路径 */
    fun fromSegments(root: String, segments: List<String>): String {
        var current = normalize(root)
        for (segment in segments) current = join(current, segment)
        return normalize(current)
    }

    fun hasScheme(path: String): Boolean {
        val index = path.indexOf("://")
        return index in 1 until 12
    }
}
