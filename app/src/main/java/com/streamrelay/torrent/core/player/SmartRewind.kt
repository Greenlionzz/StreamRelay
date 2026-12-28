package com.streamrelay.torrent.core.player

/**
 * Pure helper calculating escalating auto-rewind duration based on how long playback was paused,
 * matching popular audiobook players (Smart AudioBook Player, Voice, Pocket Casts).
 */
object SmartRewind {
    private const val TWO_MINUTES_MS = 2L * 60_000L
    private const val TEN_MINUTES_MS = 10L * 60_000L
    private const val THIRTY_MINUTES_MS = 30L * 60_000L
    private const val ONE_HOUR_MS = 60L * 60_000L

    fun calculateRewindMs(pausedDurationMs: Long): Long = when {
        pausedDurationMs < TWO_MINUTES_MS -> 0L
        pausedDurationMs < TEN_MINUTES_MS -> 5_000L
        pausedDurationMs < THIRTY_MINUTES_MS -> 10_000L
        pausedDurationMs < ONE_HOUR_MS -> 15_000L
        else -> 30_000L
    }

    fun applyRewind(positionMs: Long, pausedDurationMs: Long): Long {
        if (positionMs <= 0L) return 0L
        val rewindMs = calculateRewindMs(pausedDurationMs)
        return (positionMs - rewindMs).coerceAtLeast(0L)
    }

    fun formatLabel(rewindMs: Long): String = "${rewindMs / 1000L}s"
}
