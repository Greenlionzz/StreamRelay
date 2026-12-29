package com.streamrelay.torrent.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterModelsTest {

    @Test
    fun `round trips chapters through codec and sorts by track and startMs`() {
        val input = listOf(
            AudioChapter("Part 2 Ch 1", startMs = 0L, lengthMs = 30_000L, trackIndex = 1),
            AudioChapter("Ch 2", startMs = 60_000L, lengthMs = 45_000L, trackIndex = 0),
            AudioChapter("Ch 1", startMs = 0L, lengthMs = 60_000L, trackIndex = 0)
        )
        val encoded = ChapterCodec.encode(input)
        val decoded = ChapterCodec.decode(encoded)
        assertEquals(listOf("Ch 1", "Ch 2", "Part 2 Ch 1"), decoded.map { it.title })
        assertEquals(105_000L, decoded[1].endMs)
    }

    @Test
    fun `handles empty and malformed json gracefully`() {
        assertEquals("[]", ChapterCodec.encode(emptyList()))
        assertTrue(ChapterCodec.decode("").isEmpty())
        assertTrue(ChapterCodec.decode("not json").isEmpty())
    }

    @Test
    fun `resolves active chapter index for track and position`() {
        val chapters = listOf(
            AudioChapter("Ch 1", 0L, 60_000L, 0),
            AudioChapter("Ch 2", 60_000L, 60_000L, 0),
            AudioChapter("Ch 3", 120_000L, 60_000L, 0)
        )
        assertEquals(0, ChapterCodec.resolveActiveIndex(chapters, 0, 5_000L))
        assertEquals(1, ChapterCodec.resolveActiveIndex(chapters, 0, 60_000L))
        assertEquals(2, ChapterCodec.resolveActiveIndex(chapters, 0, 125_000L))
        assertEquals(-1, ChapterCodec.resolveActiveIndex(emptyList(), 0, 0L))
    }

    @Test
    fun `parses and formats timestamps`() {
        assertEquals(45_000L, ChapterCodec.parseTimestampToMs("45"))
        assertEquals(125_000L, ChapterCodec.parseTimestampToMs("2:05"))
        assertEquals(3_723_000L, ChapterCodec.parseTimestampToMs("1:02:03"))
        assertNull(ChapterCodec.parseTimestampToMs("1:60"))
        assertNull(ChapterCodec.parseTimestampToMs("bad"))

        assertEquals("2:05", ChapterCodec.formatMs(125_000L))
        assertEquals("1:02:03", ChapterCodec.formatMs(3_723_000L))
    }
}
