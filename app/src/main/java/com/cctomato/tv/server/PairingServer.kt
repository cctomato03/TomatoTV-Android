package com.cctomato.tv.server

import com.cctomato.tv.util.Logger
import fi.iki.elonen.NanoHTTPD
import java.net.URLDecoder
import java.security.SecureRandom

/** 手机端表单提交的内容（字段与规范 §7.5 一致） */
data class PairingForm(
    val type: String = "LOCAL",
    val name: String = "",
    val localPath: String = "",
    val url: String = "",
    val host: String = "",
    val port: String = "",
    val share: String = "",
    val rootPath: String = "",
    val domain: String = "",
    val username: String = "",
    val password: String = "",
    val secure: String = ""
)

data class PairingSession(val url: String, val port: Int, val token: String)

/** 单条地址扫码填写（流媒体 / IPTV）时手机端表单的文案配置 */
data class PairingPage(
    val title: String,
    val hint: String,
    val label: String,
    val placeholder: String
)

/**
 * 智慧屏扫码填写参数的极简 HTTP/1.1 服务（对齐鸿蒙 PairingServer.ets）：
 * - 监听 0.0.0.0，端口 8765–8785 自动选空闲；
 * - GET `/` 返回手机端表单 HTML，POST `/submit` 解析 application/x-www-form-urlencoded；
 * - token 校验失败返回 403；提交成功后 token 立即失效；关闭弹层立即 stop()。
 */
class PairingServer(
    private val handler: (PairingForm) -> Unit,
    private val onSubmitted: () -> Unit = {},
    private val page: PairingPage? = null
) : NanoHTTPD("0.0.0.0", 8765) {

    @Volatile
    private var token: String = ""

    @Volatile
    private var submitted: Boolean = false

    private var chosenPort: Int = 0

    /** NanoHTTPD.serve 是实例方法：根实例与候选端口实例都委托到同一个 handle */
    override fun serve(session: IHTTPSession): Response = handle(session)

    fun startServer(): PairingSession {
        token = randomToken()
        var lastError: Exception? = null
        for (candidate in 8765..8785) {
            try {
                val server = PairingServerInstance(candidate, this)
                server.start(SOCKET_READ_TIMEOUT, false)
                chosenPort = candidate
                val ip = LanAddress.firstIpv4()
                val url = "http://$ip:$chosenPort/?t=$token"
                Logger.info("PairingServer", "已启动局域网服务 $url")
                activeServer = server
                return PairingSession(url, chosenPort, token)
            } catch (err: Exception) {
                lastError = err
            }
        }
        throw IllegalStateException("无法在 8765-8785 范围内监听端口: ${lastError?.message}")
    }

    private var activeServer: PairingServerInstance? = null

    fun stopServer() {
        token = ""
        try {
            activeServer?.stop()
        } catch (err: Exception) {
            Logger.warn("PairingServer", "停止服务失败: ${err.message}")
        }
        activeServer = null
    }

    fun isRunning(): Boolean = activeServer != null

    internal fun handle(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        // NanoHTTPD 的 session.uri 只含路径，查询串在 queryParameterString
        val query = parseQuery(session.queryParameterString ?: "")
        val provided = query["t"] ?: ""
        val valid = token.isNotEmpty() && provided == token
        if (session.method == Method.GET) {
            if (!valid) return html(Response.Status.FORBIDDEN, htmlMessage("链接已失效", "请在智慧屏上重新打开二维码后重试。"))
            val body = if (page != null) urlFormHtml(provided, page) else formHtml(provided)
            return html(Response.Status.OK, body)
        }
        if (session.method == Method.POST) {
            val body = readBody(session)
            val form = parseBody(body)
            if (!valid) {
                return html(Response.Status.FORBIDDEN, htmlMessage("链接已失效", "请在智慧屏上重新打开二维码后重试。"))
            }
            token = ""
            submitted = true
            handler(form)
            onSubmitted()
            return html(Response.Status.OK, htmlMessage("已提交", "请回到智慧屏核对参数并点击保存，本链接已失效。"))
        }
        return html(Response.Status.METHOD_NOT_ALLOWED, htmlMessage("不支持的请求", "只支持 GET 和 POST。"))
    }

    private fun readBody(session: IHTTPSession): String {
        return try {
            val files = HashMap<String, String>()
            session.parseBody(files)
            val raw = files["postData"]
            if (!raw.isNullOrEmpty()) {
                raw
            } else {
                // 某些 NanoHTTPD 版本把 urlencoded 表单直接解析进 parameters
                session.parameters.entries
                    .filter { it.key != "t" }
                    .joinToString("&") { (k, v) ->
                        "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v.firstOrNull() ?: "", "UTF-8")}"
                    }
            }
        } catch (err: Exception) {
            ""
        }
    }

    private fun html(status: Response.Status, body: String): Response {
        val resp = newFixedLengthResponse(status, "text/html; charset=utf-8", body)
        resp.addHeader("Cache-Control", "no-store")
        return resp
    }

    private fun parseQuery(query: String): Map<String, String> = PairingFormCodec.parseQuery(query)

    private fun parseBody(body: String): PairingForm = PairingFormCodec.parseBody(body)

    private fun decode(text: String): String = PairingFormCodec.decode(text)

    private fun randomToken(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyz23456789"
        val random = SecureRandom()
        val sb = StringBuilder()
        repeat(10) { sb.append(alphabet[random.nextInt(alphabet.length)]) }
        return sb.toString()
    }

    private fun htmlMessage(title: String, detail: String): String =
        "<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>$title</title>" +
            "<style>body{font-family:-apple-system,'HarmonyOS Sans',sans-serif;background:#FFFBF8;color:#241B18;" +
            "margin:0;padding:32px 20px}h1{font-size:22px;margin:0 0 12px}p{color:#7A6A63;font-size:15px;line-height:1.6}" +
            "</style></head><body>" +
            "<h1>$title</h1><p>$detail</p></body></html>"

    private fun urlFormHtml(token: String, page: PairingPage): String {
        val action = "/submit?t=$token"
        return "<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>${esc(page.title)}</title>" +
            "<style>" +
            "body{font-family:-apple-system,'HarmonyOS Sans',sans-serif;background:#FFFBF8;color:#241B18;" +
            "margin:0;padding:20px}header{padding:8px 0 16px}h1{font-size:20px;margin:0 0 4px}" +
            "p.hint{color:#7A6A63;font-size:13px;margin:0}label{display:block;font-size:13px;color:#7A6A63;margin:16px 0 6px}" +
            "input{width:100%;box-sizing:border-box;padding:12px;font-size:15px;border:1px solid #EFE1DA;" +
            "border-radius:12px;background:#fff;color:#241B18}" +
            "button{margin-top:24px;width:100%;padding:14px;font-size:16px;border:0;border-radius:999px;" +
            "background:#E54835;color:#fff;font-weight:600}" +
            "</style></head><body>" +
            "<header><h1>${esc(page.title)}</h1><p class=\"hint\">${esc(page.hint)}</p></header>" +
            "<form method=\"post\" action=\"$action\">" +
            "<label>${esc(page.label)}</label>" +
            "<input name=\"url\" type=\"url\" inputmode=\"url\" autocomplete=\"off\" placeholder=\"${esc(page.placeholder)}\" required>" +
            "<button type=\"submit\">提交到大屏</button></form></body></html>"
    }

    private fun formHtml(token: String): String {
        val action = "/submit?t=$token"
        return "<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>番茄TV 添加存储</title>" +
            "<style>" +
            "body{font-family:-apple-system,'HarmonyOS Sans',sans-serif;background:#FFFBF8;color:#241B18;" +
            "margin:0;padding:20px}header{padding:8px 0 16px}h1{font-size:20px;margin:0 0 4px}" +
            "p.hint{color:#7A6A63;font-size:13px;margin:0}label{display:block;font-size:13px;color:#7A6A63;margin:16px 0 6px}" +
            "input,select{width:100%;box-sizing:border-box;padding:12px;font-size:15px;border:1px solid #EFE1DA;" +
            "border-radius:12px;background:#fff;color:#241B18}" +
            "button{margin-top:24px;width:100%;padding:14px;font-size:16px;border:0;border-radius:999px;" +
            "background:#E54835;color:#fff;font-weight:600}" +
            ".row{display:none}.row.active{display:block}" +
            "</style></head><body>" +
            "<header><h1>番茄TV</h1><p class=\"hint\">在智慧屏上核对后点击保存，提交后本链接失效。</p></header>" +
            "<form method=\"post\" action=\"$action\">" +
            "<label>类型</label><select name=\"type\" id=\"type\" onchange=\"switchType()\">" +
            "<option value=\"LOCAL\">本机目录</option><option value=\"WEBDAV\">WebDAV</option>" +
            "<option value=\"SMB\">SMB</option><option value=\"FTP\">FTP</option></select>" +
            "<label>名称</label><input name=\"name\" placeholder=\"例如：家里的 NAS\" required>" +
            "<div class=\"row active\" id=\"row-local\"><label>目录路径</label>" +
            "<input name=\"localPath\" placeholder=\"智慧屏可访问的目录路径\"></div>" +
            "<div class=\"row\" id=\"row-webdav\"><label>服务器地址</label>" +
            "<input name=\"url\" placeholder=\"https://example.com/dav\"></div>" +
            "<div class=\"row\" id=\"row-host\"><label>服务器地址</label><input name=\"host\" placeholder=\"主机名或 IP\"></div>" +
            "<div class=\"row\" id=\"row-port\"><label>端口</label><input name=\"port\" placeholder=\"445 / 21\"></div>" +
            "<div class=\"row\" id=\"row-smb\"><label>共享名</label><input name=\"share\" placeholder=\"share\"></div>" +
            "<div class=\"row\" id=\"row-root\"><label>根路径</label><input name=\"rootPath\" placeholder=\"可留空\"></div>" +
            "<div class=\"row\" id=\"row-smb\"><label>域</label><input name=\"domain\" placeholder=\"可留空\"></div>" +
            "<div class=\"row\" id=\"row-creds\"><label>用户名</label><input name=\"username\" placeholder=\"可留空\"></div>" +
            "<div class=\"row\" id=\"row-creds\"><label>密码</label><input name=\"password\" type=\"password\"></div>" +
            "<div class=\"row\" id=\"row-ftp\"><label>使用 FTPS（TLS：隐式 990 / 显式 21）</label>" +
            "<select name=\"secure\"><option value=\"false\">否</option><option value=\"true\">是</option></select></div>" +
            "<button type=\"submit\">提交到智慧屏</button></form>" +
            "<script>" +
            "function switchType(){var t=document.getElementById('type').value;" +
            "var map={LOCAL:['row-local'],WEBDAV:['row-webdav','row-creds'],SMB:['row-host','row-port','row-smb','row-root','row-creds']," +
            "FTP:['row-host','row-port','row-root','row-creds','row-ftp']};" +
            "document.querySelectorAll('.row').forEach(function(el){el.classList.remove('active')});" +
            "map[t].forEach(function(id){document.querySelectorAll('#'+id).forEach(function(el)" +
            "{el.classList.add('active')})})}" +
            "window.addEventListener('load',switchType);" +
            "</script></body></html>"
    }

    private fun esc(text: String): String = text
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** 每个实例独立：NanoHTTPD 的 serve 是实例方法，这里做一个委托包装 */
    private class PairingServerInstance(port: Int, private val owner: PairingServer) : NanoHTTPD("0.0.0.0", port) {
        override fun serve(session: IHTTPSession): Response = owner.handle(session)
    }
}
