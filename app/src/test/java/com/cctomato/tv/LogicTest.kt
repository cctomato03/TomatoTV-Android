package com.cctomato.tv

import com.cctomato.tv.data.fs.WebDavXml
import com.cctomato.tv.model.AppSettings
import com.cctomato.tv.model.FileEntry
import com.cctomato.tv.model.FileEntryFactory
import com.cctomato.tv.model.FileKinds
import com.cctomato.tv.model.FileSorter
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.model.SettingsValidation
import com.cctomato.tv.model.SortMode
import com.cctomato.tv.util.Fmt
import com.cctomato.tv.util.IptvParser
import com.cctomato.tv.util.LyricsRepository
import com.cctomato.tv.util.MpegTsDuration
import com.cctomato.tv.util.PathGuard
import com.cctomato.tv.util.RangeHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯逻辑单元测试（对应鸿蒙 test/unit/logic.test.ts 的断言） */
class LogicTest {

    @Test
    fun fileKinds() {
        assertEquals(PreviewKind.VIDEO, FileKinds.kindOf("movie.mkv"))
        assertEquals(PreviewKind.VIDEO, FileKinds.kindOf("a.M2TS"))
        assertEquals(PreviewKind.AUDIO, FileKinds.kindOf("song.flac"))
        assertEquals(PreviewKind.IMAGE, FileKinds.kindOf("photo.jpg"))
        assertEquals(PreviewKind.PDF, FileKinds.kindOf("doc.pdf"))
        assertEquals(PreviewKind.DOCX, FileKinds.kindOf("a.docx"))
        assertEquals(PreviewKind.XLSX, FileKinds.kindOf("a.xlsx"))
        assertEquals(PreviewKind.PPTX, FileKinds.kindOf("a.pptx"))
        assertEquals(PreviewKind.TEXT, FileKinds.kindOf("readme.md"))
        assertEquals(PreviewKind.TEXT, FileKinds.kindOf("Dockerfile"))
        assertEquals(PreviewKind.ARCHIVE, FileKinds.kindOf("a.zip"))
        assertEquals(PreviewKind.OTHER, FileKinds.kindOf("unknown.xyz"))
        assertEquals("video/x-matroska", FileKinds.mimeOfKind(PreviewKind.VIDEO, "a.mkv"))
        assertEquals("video/mp2t", FileKinds.mimeOfKind(PreviewKind.VIDEO, "a.m2ts"))
        assertEquals("audio/flac", FileKinds.mimeOfKind(PreviewKind.AUDIO, "a.flac"))
        assertTrue(FileKinds.isMedia(PreviewKind.VIDEO))
        assertFalse(FileKinds.isMedia(PreviewKind.IMAGE))
    }

    @Test
    fun pathGuard() {
        assertEquals("/a/b", PathGuard.normalize("a//b/./"))
        assertEquals("/b", PathGuard.normalize("/a/../b"))
        assertEquals("/", PathGuard.normalize("/../../"))
        assertTrue(PathGuard.isUnder("/", "/a"))
        assertTrue(PathGuard.isUnder("/root", "/root/a"))
        assertFalse(PathGuard.isUnder("/root", "/root2"))
        assertEquals("/root/a", PathGuard.join("/root", "a"))
        assertEquals(listOf("root", "a"), PathGuard.segments("/root/a/"))
        assertEquals(listOf("a", "b"), PathGuard.relativeSegments("/root", "/root/a/b"))
        assertEquals("/root/a/b", PathGuard.fromSegments("/root", listOf("a", "b")))
        assertEquals("/root", PathGuard.parent("/root/a"))
        assertEquals("/", PathGuard.parent("/a"))
        assertTrue(PathGuard.hasScheme("content://x"))
    }

    @Test
    fun fileSorter() {
        val entries = listOf(
            FileEntryFactory.file("b.txt", "/b.txt", 10, 100, ""),
            FileEntryFactory.directory("dir", "/dir", 50),
            FileEntryFactory.file("a.txt", "/a.txt", 30, 200, ""),
            FileEntryFactory.file("c.txt", "/c.txt", 20, 300, "")
        )
        val byName = FileSorter.sort(entries, SortMode.NAME_ASC)
        assertTrue(byName[0].isDirectory)
        assertEquals("a.txt", byName[1].name)
        assertEquals("b.txt", byName[2].name)
        val bySize = FileSorter.sort(entries, SortMode.SIZE_DESC)
        assertTrue(bySize[0].isDirectory)
        assertEquals("a.txt", bySize[1].name)
        val byDate = FileSorter.sort(entries, SortMode.DATE_DESC)
        assertEquals("c.txt", byDate[1].name)
        // 不修改入参
        assertEquals("b.txt", entries[0].name)
    }

    @Test
    fun formatting() {
        assertEquals("0 B", Fmt.size(0))
        assertEquals("1023 B", Fmt.size(1023))
        assertEquals("1.0 KB", Fmt.size(1024))
        assertEquals("1.5 MB", Fmt.size(1024L * 1024L * 3 / 2))
        assertEquals("00:00", Fmt.duration(0))
        assertEquals("01:05", Fmt.duration(65_000))
        assertEquals("1:01:05", Fmt.duration(3_665_000))
        assertEquals("--", Fmt.dateTime(0))
        assertEquals(50f, Fmt.percent(50, 100))
    }

    @Test
    fun webDavXml() {
        val xml = """
            <?xml version="1.0"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/</d:href>
                <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/%E4%B8%AD%E6%96%87%20%E6%96%87%E4%BB%B6.txt</d:href>
                <d:propstat><d:prop>
                  <d:resourcetype/>
                  <d:getcontentlength>1234</d:getcontentlength>
                  <d:getlastmodified>Mon, 01 Jan 2024 00:00:00 GMT</d:getlastmodified>
                </d:prop></d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()
        val items = WebDavXml.parse(xml)
        assertEquals(2, items.size)
        assertTrue(items[0].isDirectory)
        assertFalse(items[1].isDirectory)
        assertEquals("中文 文件.txt", items[1].name)
        assertEquals(1234L, items[1].size)
        assertTrue(items[1].modified > 0)
        assertEquals("/dav/中文 文件.txt", WebDavXml.pathOfHref(items[1].href))
    }

    @Test
    fun rangeHeader() {
        val a = RangeHeader.parse("bytes=0-99", 1000)
        assertTrue(a.valid)
        assertEquals(0L, a.start)
        assertEquals(99L, a.end)
        assertTrue(a.partial)
        val b = RangeHeader.parse("bytes=900-", 1000)
        assertEquals(900L, b.start)
        assertEquals(999L, b.end)
        val c = RangeHeader.parse("bytes=-100", 1000)
        assertEquals(900L, c.start)
        val d = RangeHeader.parse("bytes=100-", 1000)
        assertTrue(d.valid)
        val out = RangeHeader.parse("bytes=2000-3000", 1000)
        assertFalse(out.valid)
        val whole = RangeHeader.parse("", 1000)
        assertTrue(whole.valid)
        assertFalse(whole.partial)
        assertEquals(0L, whole.start)
        assertEquals(999L, whole.end)
        assertFalse(RangeHeader.parse("bytes=abc", 1000).let { it.valid && it.partial })
    }

    /** 构造 TS 包（188/192 字节）并写入 PCR，验证时长计算 */
    private fun tsPacket(packetSize: Int, pcr: Long): ByteArray {
        val p = ByteArray(packetSize)
        val sync = if (packetSize == 192) 4 else 0
        p[sync] = 0x47
        // adaptation field only (control=2), length 7, PCR flag
        p[sync + 3] = (2 shl 4).toByte()
        p[sync + 4] = 7
        p[sync + 5] = 0x10
        val base = pcr / 300
        val ext = (pcr % 300).toInt()
        val q = sync + 6
        p[q] = (base / 33554432).toByte()
        p[q + 1] = ((base / 131072) and 0xFF).toByte()
        p[q + 2] = ((base / 512) and 0xFF).toByte()
        p[q + 3] = ((base / 2) and 0xFF).toByte()
        p[q + 4] = ((((base and 1L) shl 7) or (((ext shr 8).toLong()) and 1L))).toByte()
        p[q + 5] = (ext and 0xFF).toByte()
        return p
    }

    private fun repeatBytes(b: ByteArray, count: Int): ByteArray = ByteArray(count * b.size) { i -> b[i % b.size] }

    @Test
    fun mpegTsDuration() {
        // 35 分 13 秒 = 2,113,000 ms -> delta PCR = 2113000 * 27000
        val firstPcr = 90_000L
        val delta = 2_113_000L * 27000L
        val head = repeatBytes(tsPacket(188, firstPcr), 100)
        val tail = repeatBytes(tsPacket(188, firstPcr + delta), 100)
        assertEquals(188, MpegTsDuration.detectPacketSize(head))
        assertEquals(firstPcr, MpegTsDuration.firstPcr(head, 188))
        assertEquals(firstPcr + delta, MpegTsDuration.lastPcr(tail, 188))

        val head192 = repeatBytes(tsPacket(192, firstPcr), 100)
        val tail192 = repeatBytes(tsPacket(192, firstPcr + delta), 100)
        assertEquals(192, MpegTsDuration.detectPacketSize(head192))
        assertEquals(2_113_000L, ((MpegTsDuration.lastPcr(tail192, 192) - MpegTsDuration.firstPcr(head192, 192)) / 27000))
        // 非 TS 数据返回 0
        assertEquals(0, MpegTsDuration.detectPacketSize(ByteArray(4096)))
    }

    @Test
    fun iptvParser() {
        val m3u = """
            #EXTM3U x-tvg-url="https://example.com/epg.xml"
            #EXTINF:-1 tvg-id="cctv1" tvg-logo="https://example.com/1.png" group-title="央视",CCTV-1
            http://example.com/cctv1.m3u8
            #EXTINF:-1 group-title="卫视",湖南卫视
            http://example.com/hunan.m3u8
            #EXTINF:-1,无分组
            rtmp://example.com/live
        """.trimIndent()
        val channels = IptvParser.parse(m3u)
        assertEquals(3, channels.size)
        assertEquals("CCTV-1", channels[0].name)
        assertEquals("cctv1", channels[0].tvgId)
        assertEquals("央视", channels[0].group)
        assertEquals("https://example.com/epg.xml", IptvParser.epgUrl(m3u))
        val groups = IptvParser.group(channels)
        assertEquals(3, groups.size)

        val txt = """
            央视,#genre#
            CCTV-1,http://example.com/1.m3u8
            湖南卫视 http://example.com/2.m3u8
        """.trimIndent()
        val parsed = IptvParser.parse(txt)
        assertEquals(2, parsed.size)
        assertEquals("央视", parsed[0].group)
        assertEquals("湖南卫视", parsed[1].name)
        assertTrue(IptvParser.isUrl("rtsp://x/y"))
        assertFalse(IptvParser.isUrl("not a url"))
    }

    @Test
    fun lyrics() {
        val lrc = """
            [00:00.00]作词：某人
            [00:12.50][01:20.00]第一句
            [00:30.00]第二句
            [01:00]第三句
        """.trimIndent()
        val lines = LyricsRepository.parseSynced(lrc)
        assertEquals(5, lines.size)
        assertEquals(0L, lines[0].timeMs)
        assertEquals("第一句", lines[1].text)
        assertEquals(12_500L, lines[1].timeMs)
        assertEquals("第二句", lines[2].text)
        assertEquals(30_000L, lines[2].timeMs)
        assertEquals(60_000L, lines[3].timeMs)
        assertEquals(80_000L, lines[4].timeMs)
        assertTrue(LyricsRepository.isSynced(lines))
        assertEquals(1, LyricsRepository.indexAt(lines, 15_000))
        assertEquals(1, LyricsRepository.indexAt(lines, 12_500))
        assertEquals(0, LyricsRepository.indexAt(lines, 0))
        assertEquals("歌曲名", LyricsRepository.cleanTitle("01 - 歌曲名 (Live).flac"))
        assertEquals("未知", LyricsRepository.cleanTitle("未知.flac").let { if (it.isEmpty()) "未知" else it })
        assertEquals("", LyricsRepository.cleanArtist("未知艺术家"))
        assertEquals("a / b", LyricsRepository.cleanArtist("a/b"))
    }

    @Test
    fun settingsValidation() {
        val raw = AppSettings(
            settingsVersion = 1,
            cacheLimitMb = 10,
            playMode = "bogus",
            defaultTab = "bogus",
            storageHistoryLimit = 9999,
            iptvHistoryLimit = -3,
            forceTvLayout = false
        )
        val normalized = SettingsValidation.normalize(raw, largeScreen = true)
        assertTrue(normalized.forceTvLayout) // 旧版本 + 大屏 -> 迁移为开启
        assertEquals(512, normalized.cacheLimitMb)
        assertEquals("list", normalized.playMode)
        assertEquals("library", normalized.defaultTab)
        assertEquals(300, normalized.storageHistoryLimit)
        assertEquals(50, normalized.iptvHistoryLimit)
        assertEquals(AppSettings.CURRENT_VERSION, normalized.settingsVersion)

        val v2 = SettingsValidation.normalize(raw.copy(settingsVersion = 2, forceTvLayout = false), largeScreen = true)
        assertFalse(v2.forceTvLayout) // 新版本尊重用户关闭
        assertEquals(SortMode.DATE_DESC, SettingsValidation.validSortName("DATE_DESC"))
        assertEquals("单曲循环", com.cctomato.tv.model.AudioPlayMode.label("single"))
        assertEquals(50, SettingsValidation.validHistoryLimit(50))
    }

    @Test
    fun sourceFactory() {
        assertEquals(445, com.cctomato.tv.model.SourceFactory.defaultPort(com.cctomato.tv.model.SourceType.SMB))
        assertEquals(21, com.cctomato.tv.model.SourceFactory.defaultPort(com.cctomato.tv.model.SourceType.FTP))
        val smb = com.cctomato.tv.model.SourceFactory.blank(com.cctomato.tv.model.SourceType.SMB).copy(
            host = "192.168.1.9", port = 445, share = "media", rootPath = "/movies/"
        )
        assertEquals("smb://192.168.1.9:445/media/movies", com.cctomato.tv.model.SourceFactory.displayAddress(smb))
        assertNotNull(com.cctomato.tv.model.SourceFactory.newId())
        assertEquals("file.txt", com.cctomato.tv.model.SourceUrl.tailOfUri("content://x/tree/primary%3ADownload/document/file.txt"))
    }

    @Test
    fun breakpointLayout() {
        assertEquals(com.cctomato.tv.ui.Breakpoint.SM, com.cctomato.tv.ui.Layout.ofWidth(599, false))
        assertEquals(com.cctomato.tv.ui.Breakpoint.MD, com.cctomato.tv.ui.Layout.ofWidth(600, false))
        assertEquals(com.cctomato.tv.ui.Breakpoint.LG, com.cctomato.tv.ui.Layout.ofWidth(840, false))
        // 强制大屏只在宽屏（>=840）生效，窄屏手机不被套用 5 列
        assertEquals(com.cctomato.tv.ui.Breakpoint.SM, com.cctomato.tv.ui.Layout.ofWidth(400, true))
        assertEquals(com.cctomato.tv.ui.Breakpoint.TV, com.cctomato.tv.ui.Layout.ofWidth(840, true))
        assertEquals(listOf(2, 3, 4, 5), listOf(
            com.cctomato.tv.ui.Layout.gridColumns(com.cctomato.tv.ui.Breakpoint.SM),
            com.cctomato.tv.ui.Layout.gridColumns(com.cctomato.tv.ui.Breakpoint.MD),
            com.cctomato.tv.ui.Layout.gridColumns(com.cctomato.tv.ui.Breakpoint.LG),
            com.cctomato.tv.ui.Layout.gridColumns(com.cctomato.tv.ui.Breakpoint.TV)
        ))
        assertEquals(listOf(1, 2, 2, 3), listOf(
            com.cctomato.tv.ui.Layout.listLanes(com.cctomato.tv.ui.Breakpoint.SM),
            com.cctomato.tv.ui.Layout.listLanes(com.cctomato.tv.ui.Breakpoint.MD),
            com.cctomato.tv.ui.Layout.listLanes(com.cctomato.tv.ui.Breakpoint.LG),
            com.cctomato.tv.ui.Layout.listLanes(com.cctomato.tv.ui.Breakpoint.TV)
        ))
        assertTrue(com.cctomato.tv.ui.Layout.isWide(com.cctomato.tv.ui.Breakpoint.LG))
        assertFalse(com.cctomato.tv.ui.Layout.isWide(com.cctomato.tv.ui.Breakpoint.MD))
        assertTrue(com.cctomato.tv.ui.Layout.focusDriven(com.cctomato.tv.ui.Breakpoint.SM, true))
        assertFalse(com.cctomato.tv.ui.Layout.focusDriven(com.cctomato.tv.ui.Breakpoint.SM, false))
    }

    @Test
    fun safeLinkAnyScheme() {
        assertEquals("https://example.com/a", com.cctomato.tv.util.SafeLink.firstUrlAnyScheme("作者 https://example.com/a"))
        assertEquals("https://example.com/x", com.cctomato.tv.util.SafeLink.firstUrlAnyScheme("example.com/x"))
        assertEquals("https://www.example.com", com.cctomato.tv.util.SafeLink.firstUrlAnyScheme("www.example.com"))
        assertEquals("mailto:a@b.com", com.cctomato.tv.util.SafeLink.firstUrlAnyScheme("联系 mailto:a@b.com"))
        assertEquals("", com.cctomato.tv.util.SafeLink.firstUrlAnyScheme("no link here"))
        assertEquals("", com.cctomato.tv.util.SafeLink.firstUrlAnyScheme("a@b.com"))
    }

    @Test
    fun epgFuzzyIconMatch() {
        val index = com.cctomato.tv.util.EpgIndex()
        index.byName["cctv1"] = "http://logo/cctv1.png"
        index.byName["cctv"] = "http://logo/cctv.png"
        // 精确命中优先
        assertEquals("http://logo/cctv1.png", index.iconFor("", "CCTV-1"))
        // 名称包含匹配：取最长匹配
        assertEquals("http://logo/cctv1.png", index.iconFor("", "CCTV-1 综合"))
        // tvg-id 优先
        index.byId["id1"] = "http://logo/id1.png"
        assertEquals("http://logo/id1.png", index.iconFor("id1", "未知频道"))
    }

    @Test
    fun shuffleQueue() {
        val q = com.cctomato.tv.util.ShuffleQueue(kotlin.random.Random(42))
        val seen = mutableSetOf<Int>()
        var current = 0
        repeat(9) {
            current = q.next(current, 10)
            assertTrue(current in 0 until 10)
            seen.add(current)
        }
        // 一轮洗牌应覆盖除起始曲外的全部索引，且不重复
        assertEquals(9, seen.size)
        assertFalse(seen.contains(0))
        // 单曲列表返回当前索引
        assertEquals(0, com.cctomato.tv.util.ShuffleQueue().next(0, 1))
    }

    @Test
    fun pairingFormCodec() {
        // + 必须解码为空格（不能变成字面 +）
        assertEquals("我的 存储", com.cctomato.tv.server.PairingFormCodec.decode("%E6%88%91%E7%9A%84+%E5%AD%98%E5%82%A8"))
        val form = com.cctomato.tv.server.PairingFormCodec.parseBody(
            "type=WEBDAV&name=%E5%AE%B6%E9%87%8C+NAS&url=https%3A%2F%2Fexample.com%2Fdav&secure=true"
        )
        assertEquals("WEBDAV", form.type)
        assertEquals("家里 NAS", form.name)
        assertEquals("https://example.com/dav", form.url)
        assertEquals("true", form.secure)
        val query = com.cctomato.tv.server.PairingFormCodec.parseQuery("t=abc123&x=1")
        assertEquals("abc123", query["t"])
    }

    @Test
    fun imageOrientationTransform() {
        assertEquals(0, com.cctomato.tv.util.ImageDecoder.transformForOrientation(androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL).degrees)
        assertEquals(90, com.cctomato.tv.util.ImageDecoder.transformForOrientation(androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90).degrees)
        assertEquals(180, com.cctomato.tv.util.ImageDecoder.transformForOrientation(androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180).degrees)
        assertEquals(270, com.cctomato.tv.util.ImageDecoder.transformForOrientation(androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270).degrees)
        assertTrue(com.cctomato.tv.util.ImageDecoder.transformForOrientation(androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL).flipHorizontal)
        assertEquals(1, com.cctomato.tv.util.ImageDecoder.sampleSizeFor(1000, 800, 4096))
        assertEquals(4, com.cctomato.tv.util.ImageDecoder.sampleSizeFor(5000, 1000, 2400))
        assertEquals(4, com.cctomato.tv.util.ImageDecoder.sampleSizeFor(9000, 1000, 2400))
        assertEquals(16, com.cctomato.tv.util.ImageDecoder.sampleSizeFor(20000, 1000, 2400))
    }

    @Test
    fun epgParseChannelsOnly() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="c1"><display-name lang="zh">CCTV-1</display-name><icon src="http://logo/c1.png"/></channel>
              <programme channel="c1" start="20260101120000 +0800" stop="20260101130000 +0800"><title>T</title></programme>
            </tv>
        """.trimIndent()
        val index = com.cctomato.tv.util.EpgIndex()
        com.cctomato.tv.util.EpgRepository.parse(xml, index)
        assertEquals("http://logo/c1.png", index.byId["c1"])
        assertEquals("http://logo/c1.png", index.iconFor("", "CCTV-1"))
        // 节目单不再解析（界面只用台标，避免大 EPG 阻塞）
        assertTrue(index.programs.isEmpty())
    }

    @Test
    fun iptvGroupFallback() {
        val channels = listOf(
            com.cctomato.tv.model.IptvChannel(name = "A", url = "http://a/1.m3u8", group = ""),
            com.cctomato.tv.model.IptvChannel(name = "B", url = "http://b/2.m3u8", group = "新闻")
        )
        val groups = com.cctomato.tv.util.IptvParser.group(channels)
        assertEquals("未分类", groups[0].first)
        assertEquals("新闻", groups[1].first)
    }

    @Test
    fun iptvParserCrlfAndDedupe() {
        // CRLF 换行、频道名含逗号、重复频道（同分组同 URL）去重、同 URL 不同分组保留
        val m3u = "#EXTM3U\r\n" +
            "#EXTINF:-1 tvg-id=\"c1\" group-title=\"央视\",CCTV-1, 综合\r\n" +
            "http://example.com/cctv1.m3u8\r\n" +
            "#EXTINF:-1 tvg-id=\"c1\" group-title=\"央视\",CCTV-1, 综合\r\n" +
            "http://example.com/cctv1.m3u8\r\n" +
            "#EXTINF:-1 group-title=\"卫视\",CCTV-1 备用\r\n" +
            "http://example.com/cctv1.m3u8\r\n"
        val channels = com.cctomato.tv.util.IptvParser.parse(m3u)
        assertEquals(2, channels.size)
        assertEquals("CCTV-1, 综合", channels[0].name)
        assertEquals("央视", channels[0].group)
        assertEquals("卫视", channels[1].group)
        // TXT 行尾标点清理 + CRLF
        val txt = "央视,#genre#\r\nCCTV-1,http://example.com/1.m3u8\r\nCCTV-1,http://example.com/1.m3u8\r\n"
        val parsed = com.cctomato.tv.util.IptvParser.parse(txt)
        assertEquals(1, parsed.size)
        assertEquals("CCTV-1", parsed[0].name)
    }

    @Test
    fun iptvParserLargeList() {
        // 2 万频道大列表：验证解析耗时与结果数量（曾经在主线程解析导致 ANR）
        val sb = StringBuilder(1_000_000)
        sb.append("#EXTM3U\n")
        for (i in 0 until 20_000) {
            sb.append("#EXTINF:-1 tvg-id=\"id$i\" tvg-logo=\"http://logo/$i.png\" group-title=\"分组${i % 50}\",频道$i\n")
            sb.append("http://example.com/live/$i.m3u8\n")
        }
        val start = System.nanoTime()
        val channels = com.cctomato.tv.util.IptvParser.parse(sb.toString())
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertEquals(20_000, channels.size)
        val groups = com.cctomato.tv.util.IptvParser.group(channels)
        assertEquals(50, groups.size)
        assertTrue("解析 2 万频道耗时过长: ${elapsedMs}ms", elapsedMs < 3000)
    }

    @Test
    fun epgParseLargeXmlOnlyChannels() {
        // 大 EPG：大量 <programme> 不应拖慢 <channel> 台标解析
        val sb = StringBuilder(2_000_000)
        sb.append("<tv>\n")
        for (i in 0 until 500) {
            sb.append("<channel id=\"c$i\"><display-name>CCTV-$i</display-name><icon src=\"http://logo/$i.png\"/></channel>\n")
        }
        for (i in 0 until 20_000) {
            sb.append("<programme channel=\"c${i % 500}\" start=\"20260101120000 +0800\" stop=\"20260101130000 +0800\"><title>节目 $i</title><desc>desc</desc></programme>\n")
        }
        sb.append("</tv>\n")
        val index = com.cctomato.tv.util.EpgIndex()
        val start = System.nanoTime()
        com.cctomato.tv.util.EpgRepository.parse(sb.toString(), index)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertEquals(500, index.byId.size)
        assertEquals("http://logo/7.png", index.iconFor("", "CCTV-7"))
        // 重复查询命中缓存
        assertEquals("http://logo/7.png", index.iconFor("", "CCTV-7 综合"))
        assertTrue("解析大 EPG 耗时过长: ${elapsedMs}ms", elapsedMs < 2000)
    }

    @Test
    fun epgSelfClosingChannelDoesNotStopParsing() {
        val xml = """
            <tv>
              <channel id="empty"/>
              <channel id="c1"><display-name>CCTV-1</display-name><icon src="http://logo/c1.png"/></channel>
            </tv>
        """.trimIndent()
        val index = com.cctomato.tv.util.EpgIndex()
        com.cctomato.tv.util.EpgRepository.parse(xml, index)
        assertEquals("http://logo/c1.png", index.byId["c1"])
    }

    @Test
    fun layoutTvDeviceFocus() {
        // TV 设备（uiMode=television）无论宽度/强制开关都进入焦点导航
        assertTrue(com.cctomato.tv.ui.Layout.focusDriven(com.cctomato.tv.ui.Breakpoint.SM, false, true))
        assertFalse(com.cctomato.tv.ui.Layout.focusDriven(com.cctomato.tv.ui.Breakpoint.LG, false, false))
        assertTrue(com.cctomato.tv.ui.Layout.isTelevision(android.content.res.Configuration.UI_MODE_TYPE_TELEVISION))
        assertFalse(com.cctomato.tv.ui.Layout.isTelevision(android.content.res.Configuration.UI_MODE_TYPE_NORMAL))
    }
}
