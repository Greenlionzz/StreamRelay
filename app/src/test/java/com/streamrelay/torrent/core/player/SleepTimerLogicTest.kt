package com.streamrelay.torrent.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerLogicTest {

    @Test
    fun `auto sleep window handles overnight wraparound and daytime window`() {
        val startOvernight = 22 * 60 + 30
        val endOvernight = 6 * 60
        assertTrue(SleepTimerLogic.isWithinAutoSleepWindow(22 * 60 + 30, startOvernight, endOvernight))
        assertTrue(SleepTimerLogic.isWithinAutoSleepWindow(23 * 60 + 59, startOvernight, endOvernight))
        assertTrue(SleepTimerLogic.isWithinAutoSleepWindow(0, startOvernight, endOvernight))
        assertTrue(SleepTimerLogic.isWithinAutoSleepWindow(5 * 60 + 59, startOvernight, endOvernight))
        assertFalse(SleepTimerLogic.isWithinAutoSleepWindow(6 * 60, startOvernight, endOvernight))
        assertFalse(SleepTimerLogic.isWithinAutoSleepWindow(14 * 60, startOvernight, endOvernight))

        val startDay = 13 * 60
        val endDay = 15 * 60
        assertTrue(SleepTimerLogic.isWithinAutoSleepWindow(13 * 60, startDay, endDay))
        assertTrue(SleepTimerLogic.isWithinAutoSleepWindow(14 * 60 + 30, startDay, endDay))
        assertFalse(SleepTimerLogic.isWithinAutoSleepWindow(15 * 60, startDay, endDay))
        assertFalse(SleepTimerLogic.isWithinAutoSleepWindow(12 * 60 + 59, startDay, endDay))

        assertFalse(SleepTimerLogic.isWithinAutoSleepWindow(10 * 60, 10 * 60, 10 * 60))
    }

    @Test
    fun `formats minute of day with wraparound`() {
        assertEquals("00:00", SleepTimerLogic.formatMinuteOfDay(0))
        assertEquals("22:30", SleepTimerLogic.formatMinuteOfDay(22 * 60 + 30))
        assertEquals("06:00", SleepTimerLogic.formatMinuteOfDay(6 * 60))
        assertEquals("23:59", SleepTimerLogic.formatMinuteOfDay(-1))
    }

    @Test
    fun `finds end of current and next chapter in track`() {
        val chapters = listOf(
            AudioChapter("Ch 1", startMs = 0L, lengthMs = 60_000L, trackIndex = 0),
            AudioChapter("Ch 2", startMs = 60_000L, lengthMs = 90_000L, trackIndex = 0),
            AudioChapter("Ch 3", startMs = 150_000L, lengthMs = 120_000L, trackIndex = 0)
        )
        assertEquals(60_000L, SleepTimerLogic.findChapterEndInTrack(chapters, 0, 15_000L, offsetChapters = 0))
        assertEquals(150_000L, SleepTimerLogic.findChapterEndInTrack(chapters, 0, 15_000L, offsetChapters = 1))
        assertEquals(270_000L, SleepTimerLogic.findChapterEndInTrack(chapters, 0, 160_000L, offsetChapters = 1))
        assertNull(SleepTimerLogic.findChapterEndInTrack(chapters, 1, 5_000L, offsetChapters = 0))
    }

    @Test
    fun `applies sleep rewind and clamps at zero`() {
        assertEquals(90_000L, SleepTimerLogic.applySleepRewind(120_000L, 30))
        assertEquals(0L, SleepTimerLogic.applySleepRewind(10_000L, 30))
        assertEquals(120_000L, SleepTimerLogic.applySleepRewind(120_000L, 0))
    }
}
