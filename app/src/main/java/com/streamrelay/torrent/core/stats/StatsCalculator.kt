package com.streamrelay.torrent.core.stats

import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.ListeningSessionEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class DailyListeningBar(
    val dateKey: String,
    val dayLabel: String,
    val minutes: Int,
    val isToday: Boolean
)

data class StatsSummary(
    val todayMinutes: Int = 0,
    val weekMinutes: Int = 0,
    val monthMinutes: Int = 0,
    val yearMinutes: Int = 0,
    val totalMinutes: Int = 0,
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val finishedThisYear: Int = 0,
    val dailyBars: List<DailyListeningBar> = emptyList(),
    val topAuthors: List<Pair<String, Int>> = emptyList(),
    val topGenres: List<Pair<String, Int>> = emptyList()
)

/**
 * Pure statistics calculator over `listening_sessions` and finished `audiobooks`.
 */
object StatsCalculator {
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val DAY_LABEL_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("E")

    fun todayKey(date: LocalDate = LocalDate.now()): String = date.format(DATE_FMT)

    fun calculate(
        sessions: List<ListeningSessionEntity>,
        books: List<AudiobookEntity>,
        today: LocalDate = LocalDate.now()
    ): StatsSummary {
        val secondsByDate = mutableMapOf<LocalDate, Long>()
        val secondsByBook = mutableMapOf<String, Long>()
        for (s in sessions) {
            if (s.secondsListened <= 0L) continue
            val d = runCatching { LocalDate.parse(s.dateKey, DATE_FMT) }.getOrNull() ?: continue
            secondsByDate[d] = (secondsByDate[d] ?: 0L) + s.secondsListened
            secondsByBook[s.audiobookId] = (secondsByBook[s.audiobookId] ?: 0L) + s.secondsListened
        }

        val todaySec = secondsByDate[today] ?: 0L
        val weekStart = today.minusDays(6)
        val monthStart = today.withDayOfMonth(1)
        val yearStart = today.withDayOfYear(1)

        var weekSec = 0L
        var monthSec = 0L
        var yearSec = 0L
        var totalSec = 0L
        for ((d, sec) in secondsByDate) {
            totalSec += sec
            if (!d.isBefore(weekStart) && !d.isAfter(today)) weekSec += sec
            if (!d.isBefore(monthStart) && !d.isAfter(today)) monthSec += sec
            if (!d.isBefore(yearStart) && !d.isAfter(today)) yearSec += sec
        }

        val activeDates = secondsByDate.filterValues { it >= 60L }.keys
        val currentStreak = computeCurrentStreak(activeDates, today)
        val longestStreak = computeLongestStreak(activeDates)

        val bars = (13 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            DailyListeningBar(
                dateKey = d.format(DATE_FMT),
                dayLabel = d.format(DAY_LABEL_FMT).take(1),
                minutes = ((secondsByDate[d] ?: 0L) / 60L).toInt(),
                isToday = offset == 0
            )
        }

        val bookById = books.associateBy { it.id }
        val authorMinutes = mutableMapOf<String, Long>()
        val genreMinutes = mutableMapOf<String, Long>()
        for ((bookId, sec) in secondsByBook) {
            val b = bookById[bookId] ?: continue
            if (b.author.isNotBlank()) {
                val primary = b.author.substringBefore(',').trim()
                if (primary.isNotBlank()) authorMinutes[primary] = (authorMinutes[primary] ?: 0L) + sec
            }
            val g = b.genre?.trim()
            if (!g.isNullOrBlank()) {
                genreMinutes[g] = (genreMinutes[g] ?: 0L) + sec
            }
        }

        val yearStartEpoch = java.time.ZonedDateTime.of(
            yearStart.atStartOfDay(),
            java.time.ZoneId.systemDefault()
        ).toInstant().toEpochMilli()
        val finishedThisYear = books.count {
            it.shelf == AudiobookEntity.SHELF_FINISHED && (it.finishedAt ?: 0L) >= yearStartEpoch
        }

        return StatsSummary(
            todayMinutes = (todaySec / 60L).toInt(),
            weekMinutes = (weekSec / 60L).toInt(),
            monthMinutes = (monthSec / 60L).toInt(),
            yearMinutes = (yearSec / 60L).toInt(),
            totalMinutes = (totalSec / 60L).toInt(),
            currentStreakDays = currentStreak,
            longestStreakDays = longestStreak,
            finishedThisYear = finishedThisYear,
            dailyBars = bars,
            topAuthors = authorMinutes.entries.sortedByDescending { it.value }.take(5).map { it.key to (it.value / 60L).toInt() },
            topGenres = genreMinutes.entries.sortedByDescending { it.value }.take(5).map { it.key to (it.value / 60L).toInt() }
        )
    }

    private fun computeCurrentStreak(activeDates: Set<LocalDate>, today: LocalDate): Int {
        var cursor = if (today in activeDates) today else today.minusDays(1)
        var streak = 0
        while (cursor in activeDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    private fun computeLongestStreak(activeDates: Set<LocalDate>): Int {
        if (activeDates.isEmpty()) return 0
        val sorted = activeDates.sorted()
        var best = 1
        var cur = 1
        for (i in 1 until sorted.size) {
            if (sorted[i] == sorted[i - 1].plusDays(1)) {
                cur++
                if (cur > best) best = cur
            } else {
                cur = 1
            }
        }
        return best
    }
}
