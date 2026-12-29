package com.cctomato.tv.server

import java.net.URLDecoder

/** 扫码表单的纯逻辑编解码（application/x-www-form-urlencoded），便于单元测试 */
object PairingFormCodec {
    /** 表单解码：`+` 表示空格（不能用 replace("+", "%2B")，否则含空格的中文名会变成字面 +） */
    fun decode(text: String): String = try {
        URLDecoder.decode(text, "UTF-8")
    } catch (err: Exception) {
        text
    }

    fun parseQuery(query: String): Map<String, String> {
        val map = HashMap<String, String>()
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            map[decode(pair.substring(0, eq))] = decode(pair.substring(eq + 1))
        }
        return map
    }

    fun parseBody(body: String): PairingForm {
        var form = PairingForm()
        for (pair in body.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val key = decode(pair.substring(0, eq))
            val value = decode(pair.substring(eq + 1))
            form = when (key) {
                "type" -> form.copy(type = value)
                "name" -> form.copy(name = value)
                "localPath" -> form.copy(localPath = value)
                "url" -> form.copy(url = value)
                "host" -> form.copy(host = value)
                "port" -> form.copy(port = value)
                "share" -> form.copy(share = value)
                "rootPath" -> form.copy(rootPath = value)
                "domain" -> form.copy(domain = value)
                "username" -> form.copy(username = value)
                "password" -> form.copy(password = value)
                "secure" -> form.copy(secure = value)
                else -> form
            }
        }
        return form
    }
}
