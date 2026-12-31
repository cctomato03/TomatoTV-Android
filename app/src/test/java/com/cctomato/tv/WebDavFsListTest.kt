package com.cctomato.tv

import com.cctomato.tv.data.fs.WebDavFs
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * WebDAV 列表自身条目过滤：PROPFIND Depth 1 返回的自身条目不能变成“同名幻影子目录”，
 * 同时服务器上真实存在的同名子目录必须保留。
 */
class WebDavFsListTest {

    private class TestServer : NanoHTTPD("127.0.0.1", 0) {
        @Volatile
        var body: String = ""

        override fun serve(session: IHTTPSession): Response {
            return newFixedLengthResponse(
                Response.Status.MULTI_STATUS,
                "application/xml; charset=utf-8",
                body
            )
        }
    }

    private lateinit var server: TestServer

    @Before
    fun setUp() {
        server = TestServer()
        server.start(5000, false)
    }

    @After
    fun tearDown() {
        server.stop()
    }

    private fun baseUrl(path: String = "/dav"): String =
        "http://127.0.0.1:${server.listeningPort}$path"

    private fun collection(href: String): String =
        "<D:response><D:href>$href</D:href><D:propstat><D:prop>" +
            "<D:resourcetype><D:collection/></D:resourcetype>" +
            "</D:prop></D:propstat></D:response>"

    private fun file(href: String, size: Long): String =
        "<D:response><D:href>$href</D:href><D:propstat><D:prop>" +
            "<D:resourcetype/><D:getcontentlength>$size</D:getcontentlength>" +
            "</D:prop></D:propstat></D:response>"

    private fun multistatus(vararg entries: String): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<D:multistatus xmlns:D=\"DAV:\">${entries.joinToString("")}</D:multistatus>"

    @Test
    fun nonRootDirectoryDoesNotListItself() = runBlocking {
        server.body = multistatus(
            collection("/dav/%E7%9B%B8%E5%86%8C/"),
            file("/dav/%E7%9B%B8%E5%86%8C/%E7%85%A7%E7%89%87.jpg", 123)
        )
        val fs = WebDavFs(baseUrl("/dav"), "", "")
        try {
            val entries = fs.list("/相册")
            assertEquals(listOf("照片.jpg"), entries.map { it.name })
            assertFalse(entries.any { it.isDirectory })
            assertEquals("/相册/照片.jpg", entries.single().path)
        } finally {
            fs.close()
        }
    }

    @Test
    fun emptyBasePathDoesNotListItself() = runBlocking {
        server.body = multistatus(
            collection("/sub/"),
            file("/sub/a.txt", 10)
        )
        val fs = WebDavFs(baseUrl(""), "", "")
        try {
            val entries = fs.list("/sub")
            assertEquals(listOf("a.txt"), entries.map { it.name })
            assertEquals("/sub/a.txt", entries.single().path)
        } finally {
            fs.close()
        }
    }

    @Test
    fun realSameNameChildDirectoryIsKept() = runBlocking {
        server.body = multistatus(
            collection("/dav/sub/"),
            collection("/dav/sub/sub/"),
            file("/dav/sub/inner.txt", 5)
        )
        val fs = WebDavFs(baseUrl("/dav"), "", "")
        try {
            val entries = fs.list("/sub")
            assertEquals(listOf("sub", "inner.txt"), entries.map { it.name })
            val child = entries.first { it.isDirectory }
            assertEquals("/sub/sub", child.path)
            assertTrue(entries.any { it.name == "inner.txt" })
        } finally {
            fs.close()
        }
    }

    @Test
    fun absoluteUriSelfHrefIsFiltered() = runBlocking {
        val origin = "http://127.0.0.1:${server.listeningPort}"
        server.body = multistatus(
            collection("$origin/dav/abs/"),
            collection("$origin/dav/abs/sub/"),
            file("$origin/dav/abs/img.png", 7)
        )
        val fs = WebDavFs(baseUrl("/dav"), "", "")
        try {
            val entries = fs.list("/abs")
            assertEquals(listOf("sub", "img.png"), entries.map { it.name })
        } finally {
            fs.close()
        }
    }

    @Test
    fun hrefWithoutBasePrefixIsFiltered() = runBlocking {
        server.body = multistatus(
            collection("/%E7%9B%B8%E5%86%8C/"),
            file("/%E7%9B%B8%E5%86%8C/%E7%85%A7%E7%89%87.jpg", 9)
        )
        val fs = WebDavFs(baseUrl("/dav"), "", "")
        try {
            val entries = fs.list("/相册")
            assertEquals(listOf("照片.jpg"), entries.map { it.name })
        } finally {
            fs.close()
        }
    }

    @Test
    fun literalPercentEncodedNameIsNotDecodedTwice() = runBlocking {
        server.body = multistatus(
            collection("/dav/a%2520b/"),
            file("/dav/a%2520b/x.txt", 3)
        )
        val fs = WebDavFs(baseUrl("/dav"), "", "")
        try {
            val entries = fs.list("/a%20b")
            assertEquals(listOf("x.txt"), entries.map { it.name })
        } finally {
            fs.close()
        }
    }
}
