package com.qqmusic.car.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun parseMultiTimestampAndTranslationAlignment() {
        val rawLrc = """
            [ti:Test Song]
            [ar:Tester]
            [00:01.5]First line
            [00:05.25][00:20.000]Chorus line
            [00:10.123]Third line
            [invalid] ignored
            [00:12.00]
        """.trimIndent()
        val rawTrans = """
            [00:01.65]第一句译文
            [00:05.25]副歌译文
            [00:10.500]超出300ms容差不应错配
            [00:20.10]副歌译文2
        """.trimIndent()

        val lines = LrcParser.parse(rawLrc, rawTrans)
        assertEquals(4, lines.size)
        assertEquals(1_500L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)
        assertEquals("第一句译文", lines[0].translation)

        assertEquals(5_250L, lines[1].timeMs)
        assertEquals("Chorus line", lines[1].text)
        assertEquals("副歌译文", lines[1].translation)

        assertEquals(10_123L, lines[2].timeMs)
        assertEquals("", lines[2].translation)

        assertEquals(20_000L, lines[3].timeMs)
        assertEquals("副歌译文2", lines[3].translation)
    }

    @Test
    fun findActiveLineIndexHandlesBoundaries() {
        val lines = listOf(
            LyricLine(1_000L, "A"),
            LyricLine(4_000L, "B"),
            LyricLine(9_500L, "C"),
        )
        assertEquals(-1, LrcParser.findActiveLineIndex(emptyList(), 5_000L))
        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 500L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 880L)) // 120ms lead
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 3_879L))
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 3_880L))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 99_000L))
    }

    @Test
    fun parseLargeLyricsStressTest() {
        val sb = StringBuilder(128 * 1024)
        val transSb = StringBuilder(128 * 1024)
        for (i in 0 until 2_000) {
            val secTotal = i * 2
            val m = secTotal / 60
            val s = secTotal % 60
            sb.append("[%02d:%02d.00]Line %d content\n".format(m, s, i))
            transSb.append("[%02d:%02d.15]译文 %d\n".format(m, s, i))
        }
        val t0 = System.nanoTime()
        val parsed = LrcParser.parse(sb.toString(), transSb.toString())
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertEquals(2_000, parsed.size)
        assertEquals("译文 1999", parsed.last().translation)
        assertTrue("2000-line LRC parse should stay fast (<500ms), got ${elapsedMs}ms", elapsedMs < 500L)
    }
}
