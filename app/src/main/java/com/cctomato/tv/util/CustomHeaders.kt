package com.cctomato.tv.util

/**
 * 来源自定义请求头：多行文本，每行一条 `名称: 值`（也接受全角冒号）。
 * 解析结果由来源 client 附加到每个 HTTP 请求；保存前用 [validate] 拦截非法行。
 */
object CustomHeaders {

    data class Field(val name: String, val value: String)

    /**
     * 解析合法行；非法行直接忽略（不让播放因脏数据崩溃）。空行跳过；
     * 同名 Header 不区分大小写，后出现的覆盖先出现的。
     */
    fun parse(raw: String): List<Field> {
        if (raw.isBlank()) return emptyList()
        val result = LinkedHashMap<String, Field>()
        for (rawLine in raw.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val (name, value) = splitLine(line) ?: continue
            if (name.isEmpty() || value.isEmpty()) continue
            if (!isValidName(name) || !isValidValue(value)) continue
            val key = name.lowercase()
            result.remove(key)
            result[key] = Field(name, value)
        }
        return result.values.toList()
    }

    /** 合法（或为空）返回 null；否则返回带行号的中文错误提示。 */
    fun validate(raw: String): String? {
        if (raw.isBlank()) return null
        raw.split('\n').forEachIndexed { index, rawLine ->
            val lineNo = index + 1
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEachIndexed
            val split = splitLine(line) ?: return "第 $lineNo 行格式应为：名称: 值"
            val name = split.first
            val value = split.second
            if (name.isEmpty()) return "第 $lineNo 行格式应为：名称: 值"
            if (!isValidName(name)) return "第 $lineNo 行 Header 名称包含非法字符"
            if (value.isEmpty()) return "第 $lineNo 行缺少 Header 值"
            if (!isValidValue(value)) return "第 $lineNo 行 Header 值包含非法字符"
        }
        return null
    }

    /** 在第一个英文或全角冒号处拆成 名称/值（值内可继续包含冒号） */
    private fun splitLine(line: String): Pair<String, String>? {
        var index = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == ':' || c == '：') {
                index = i
                break
            }
        }
        if (index < 0) return null
        return line.substring(0, index).trim() to line.substring(index + 1).trim()
    }

    /** RFC 7230 token 字符 */
    private fun isValidName(name: String): Boolean =
        name.isNotEmpty() && name.all { c ->
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "!#\$%&'*+-.^_`|~"
        }

    /** 与 OkHttp Headers.Builder 的校验规则一致：允许 HTAB、可见 ASCII 与非 ASCII 字符 */
    private fun isValidValue(value: String): Boolean =
        value.isNotEmpty() && value.all { c ->
            val code = c.code
            code == 0x09 || code in 0x20..0x7E || code >= 0xA0
        }
}
