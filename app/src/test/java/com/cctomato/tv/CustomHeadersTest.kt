package com.cctomato.tv

import com.cctomato.tv.util.CustomHeaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 来源自定义 Header 的解析与校验（多行 Key: Value） */
class CustomHeadersTest {

    @Test
    fun parseSingleHeader() {
        assertEquals(
            listOf(CustomHeaders.Field("User-Agent", "pan.baidu.com")),
            CustomHeaders.parse("User-Agent: pan.baidu.com")
        )
    }

    @Test
    fun parseMultilineHandlesCrlfBlankLinesTrimAndValueColons() {
        val raw = "User-Agent: pan.baidu.com\r\n\r\n  Referer ： https://pan.baidu.com/  \r\nX-Token: a:b:c\n"
        assertEquals(
            listOf(
                CustomHeaders.Field("User-Agent", "pan.baidu.com"),
                CustomHeaders.Field("Referer", "https://pan.baidu.com/"),
                CustomHeaders.Field("X-Token", "a:b:c")
            ),
            CustomHeaders.parse(raw)
        )
    }

    @Test
    fun parseDuplicateNameLaterLineWins() {
        assertEquals(
            listOf(CustomHeaders.Field("user-agent", "second")),
            CustomHeaders.parse("User-Agent: first\nuser-agent: second")
        )
    }

    @Test
    fun parseSkipsMalformedLines() {
        val raw = "nocolon\nGood: yes\n: novalue-name\nBad Name: x\nEmpty:\nAlso: ok"
        assertEquals(
            listOf(CustomHeaders.Field("Good", "yes"), CustomHeaders.Field("Also", "ok")),
            CustomHeaders.parse(raw)
        )
    }

    @Test
    fun parseEmptyInputGivesNoHeaders() {
        assertTrue(CustomHeaders.parse("  \n\n ").isEmpty())
    }

    @Test
    fun validateAcceptsValidMultiLineHeaders() {
        val raw = "User-Agent： pan.baidu.com\n\nReferer: https://pan.baidu.com/x\nX-Range: 0-1"
        assertNull(CustomHeaders.validate(raw))
    }

    @Test
    fun validateAcceptsBlankInput() {
        assertNull(CustomHeaders.validate(""))
        assertNull(CustomHeaders.validate(" \n "))
    }

    @Test
    fun validateReportsLineNumberWhenColonMissing() {
        val err = CustomHeaders.validate("Good: yes\nbroken line")
        assertNotNull(err)
        assertTrue(err!!.contains("第 2 行"))
    }

    @Test
    fun validateReportsInvalidHeaderName() {
        assertNotNull(CustomHeaders.validate("User Agent: x"))
        assertNotNull(CustomHeaders.validate("Bad@Name: x"))
    }

    @Test
    fun validateReportsMissingValue() {
        assertNotNull(CustomHeaders.validate("User-Agent:"))
        assertNotNull(CustomHeaders.validate("User-Agent:   "))
    }

    @Test
    fun validateReportsControlCharInValue() {
        assertNotNull(CustomHeaders.validate("X-Test: a\u0000b"))
    }
}
