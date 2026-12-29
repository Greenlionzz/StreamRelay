package com.streamrelay.torrent.core.stats

import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.ListeningSessionEntity
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class StatsCalculatorTest {

    @Test
    fun `calculates windows streaks 14 day bars and top facets`() {
        val today = LocalDate.of(2026, 12, 29)
        val todayEpoch = ZonedDateTime.of(today.atTime(10, 0), ZoneId.systemDefault()).toInstant().toEpochMilli()

        val books = listOf(
            AudiobookEntity(
                id = "b1",
                title = "Dune",
                author = "Frank Herbert",
                genre = "Sci-Fi",
                shelf = AudiobookEntity.SHELF_FINISHED,
                finishedAt = todayEpoch,
                addedAt = todayEpoch
            ),
            AudiobookEntity(
                id = "b2",
                title = "Sapiens",
                author = "Yuval Harari",
                genre = "History",
                addedAt = todayEpoch
            )
        )

        val sessions = listOf(
            ListeningSessionEntity("2026-12-29", "b1", 1800L, todayEpoch), // 30m today
            ListeningSessionEntity("2026-12-28", "b1", 1200L, todayEpoch), // 20m yesterday
            ListeningSessionEntity("2026-12-27", "b2", 600L, todayEpoch),  // 10m 2d ago
            // gap on 26th
            ListeningSessionEntity("2026-12-25", "b1", 900L, todayEpoch),  // 15m
            ListeningSessionEntity("2026-12-24", "b1", 900L, todayEpoch),  // 15m
            ListeningSessionEntity("2026-12-23", "b1", 900L, todayEpoch),  // 15m
            ListeningSessionEntity("2026-12-22", "b1", 900L, todayEpoch)   // 15m (longest streak = 4)
        )

        val summary = StatsCalculator.calculate(sessions, books, today)
        assertEquals(30, summary.todayMinutes)
        assertEquals(105, summary.weekMinutes)
        assertEquals(120, summary.totalMinutes)
        assertEquals(3, summary.currentStreakDays)
        assertEquals(4, summary.longestStreakDays)
        assertEquals(1, summary.finishedThisYear)
        assertEquals(14, summary.dailyBars.size)
        assertEquals(30, summary.dailyBars.last().minutes)
        assertEquals("Frank Herbert", summary.topAuthors.first().first)
        assertEquals("Sci-Fi", summary.topGenres.first().first)
    }
}
