package com.cctomato.tv

import com.cctomato.tv.data.fs.WebDavFs
import com.cctomato.tv.util.CustomHeaders
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** WebDAV 每个请求（PROPFIND / Range GET）都携带来源自定义 Header，且不破坏内置关键头 */
class WebDavFsHeaderTest {

    private data class RecordedRequest(val method: String, val headers: Map<String, String>)

    private class TestServer(
        private val requests: MutableList<RecordedRequest>,
        @Volatile var status: Int,
        @Volatile var body: String
    ) : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response {
            val headers = HashMap<String, String>()
            for ((k, v) in session.headers) headers[k.lowercase()] = v
            requests.add(RecordedRequest(session.method?.name ?: "", headers))
            val status = Response.Status.lookup(status) ?: Response.Status.OK
            return newFixedLengthResponse(status, "application/octet-stream", body)
        }
    }

    private lateinit var server: TestServer
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    @Before
    fun setUp() {
        server = TestServer(requests, 207, "")
        server.start(5000, false)
    }

    @After
    fun tearDown() {
        server.stop()
    }

    private fun baseUrl(): String = "http://127.0.0.1:${server.listeningPort}/dav"

    @Test
    fun propfindCarriesCustomHeadersAndKeepsBuiltInDepth() = runBlocking {
        server.status = 207
        server.body = """<?xml version="1.0" encoding="utf-8"?><d:multistatus xmlns:d="DAV:"></d:multistatus>"""
        val fs = WebDavFs(
            baseUrl(), "", "",
            CustomHeaders.parse("User-Agent: pan.baidu.com\nReferer: https://pan.baidu.com/\nDepth: 99")
        )
        try {
            fs.testConnection()
            val req = requests.single()
            assertEquals("PROPFIND", req.method)
            assertEquals("pan.baidu.com", req.headers["user-agent"])
            assertEquals("https://pan.baidu.com/", req.headers["referer"])
            assertEquals("0", req.headers["depth"])
        } finally {
            fs.close()
        }
    }

    @Test
    fun readRangeCarriesCustomHeadersAndKeepsRangeAndBasicAuth() = runBlocking {
        server.status = 206
        server.body = "0123456789"
        val fs = WebDavFs(
            baseUrl(), "alice", "secret",
            CustomHeaders.parse("User-Agent: pan.baidu.com\nRange: bytes=0-0")
        )
        try {
            val bytes = fs.readRange("/movie.mkv", 10, 10)
            assertEquals("0123456789", bytes.toString(Charsets.UTF_8))
            val req = requests.single()
            assertEquals("GET", req.method)
            assertEquals("pan.baidu.com", req.headers["user-agent"])
            assertEquals("bytes=10-19", req.headers["range"])
            // Basic alice:secret
            assertEquals("Basic YWxpY2U6c2VjcmV0", req.headers["authorization"])
        } finally {
            fs.close()
        }
    }

    @Test
    fun customAuthorizationUsedWhenNoCredentials() = runBlocking {
        server.status = 206
        server.body = "ok"
        val fs = WebDavFs(
            baseUrl(), "", "",
            CustomHeaders.parse("Authorization: Bearer tok")
        )
        try {
            fs.readRange("/a.txt", 0, 2)
            assertEquals("Bearer tok", requests.single().headers["authorization"])
        } finally {
            fs.close()
        }
    }
}
