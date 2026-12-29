package com.streamrelay.torrent.core.player

/**
 * Pure sleep timer rules supporting duration timers, end-of-chapter, end-of-next-chapter,
 * overnight auto-sleep windows, and post-sleep rewind clamping.
 */
object SleepTimerLogic {

    const val MODE_OFF = 0
    const val MODE_END_OF_CHAPTER = -1
    const val MODE_END_OF_NEXT_CHAPTER = -2

    /** Returns true when [nowMinuteOfDay] (0..1439) falls inside `[startMinute, endMinute)`, supporting overnight wrap-around. */
    fun isWithinAutoSleepWindow(
        nowMinuteOfDay: Int,
        startMinute: Int,
        endMinute: Int
    ): Boolean {
        val now = nowMinuteOfDay.coerceIn(0, 1439)
        val start = startMinute.coerceIn(0, 1439)
        val end = endMinute.coerceIn(0, 1439)
        if (start == end) return false
        return if (start < end) {
            now in start until end
        } else {
            now >= start || now < end
        }
    }

    /** Formats minute-of-day (0..1439) as `HH:MM` (24-hour). */
    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val clamped = ((minuteOfDay % 1440) + 1440) % 1440
        val h = clamped / 60
        val m = clamped % 60
        return "%02d:%02d".format(h, m)
    }

    /**
     * Finds the target chapter end timestamp (in ms relative to the current track) for
     * `offsetChapters = 0` (end of current chapter) or `1` (end of next chapter).
     * Returns `null` if no chapter boundary exists within the current track (caller falls back to track end).
     */
    fun findChapterEndInTrack(
        chapters: List<AudioChapter>,
        trackIndex: Int,
        positionMs: Long,
        offsetChapters: Int = 0
    ): Long? {
        val inTrack = chapters
            .filter { it.trackIndex == trackIndex && it.lengthMs > 0L }
            .sortedBy { it.startMs }
        if (inTrack.isEmpty()) return null
        val currentIdx = inTrack.indexOfLast { it.startMs <= positionMs + 500L }.coerceAtLeast(0)
        val targetIdx = (currentIdx + offsetChapters).coerceAtMost(inTrack.lastIndex)
        val target = inTrack[targetIdx]
        return target.startMs + target.lengthMs
    }

    /** Computes the rewound position after a sleep timer pause, clamped to >= 0. */
    fun applySleepRewind(positionMs: Long, rewindSeconds: Int): Long {
        if (rewindSeconds <= 0) return positionMs.coerceAtLeast(0L)
        return (positionMs - rewindSeconds.toLong() * 1_000L).coerceAtLeast(0L)
    }
}
