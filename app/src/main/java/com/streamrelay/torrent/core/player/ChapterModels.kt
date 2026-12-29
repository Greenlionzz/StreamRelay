package com.streamrelay.torrent.core.player

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class AudioChapter(
    val title: String,
    val startMs: Long,
    val lengthMs: Long,
    val trackIndex: Int = 0
) {
    val endMs: Long get() = startMs + lengthMs.coerceAtLeast(0L)
}

object ChapterCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(chapters: List<AudioChapter>): String =
        if (chapters.isEmpty()) "[]" else json.encodeToString(chapters)

    fun decode(raw: String): List<AudioChapter> {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return runCatching {
            json.decodeFromString<List<AudioChapter>>(raw)
                .sortedWith(compareBy({ it.trackIndex }, { it.startMs }))
        }.getOrDefault(emptyList())
    }

    /** Converts multi-file [AudioTrack] entries into chapter rows when no explicit Audnexus chapters exist. */
    fun fromTracks(tracks: List<AudioTrack>): List<AudioChapter> =
        tracks.mapIndexed { idx, track ->
            AudioChapter(
                title = track.title.ifBlank { "Part ${idx + 1}" },
                startMs = 0L,
                lengthMs = 0L,
                trackIndex = idx
            )
        }

    /** Resolves the active chapter index for a given `(trackIndex, positionMs)`. */
    fun resolveActiveIndex(
        chapters: List<AudioChapter>,
        trackIndex: Int,
        positionMs: Long
    ): Int {
        if (chapters.isEmpty()) return -1
        val sameTrackIndices = chapters.withIndex().filter { it.value.trackIndex == trackIndex }
        if (sameTrackIndices.isNotEmpty()) {
            val matched = sameTrackIndices.lastOrNull { it.value.startMs <= positionMs + 500L }
                ?: sameTrackIndices.first()
            return matched.index
        }
        return trackIndex.coerceIn(0, chapters.lastIndex)
    }

    /** Parses `HH:MM:SS` or `MM:SS` or raw seconds into milliseconds; returns `null` if invalid. */
    fun parseTimestampToMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(':')
        return when (parts.size) {
            1 -> parts[0].toLongOrNull()?.takeIf { it >= 0L }?.times(1_000L)
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val s = parts[1].toLongOrNull() ?: return null
                if (m < 0 || s !in 0..59) return null
                (m * 60L + s) * 1_000L
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val s = parts[2].toLongOrNull() ?: return null
                if (h < 0 || m !in 0..59 || s !in 0..59) return null
                (h * 3600L + m * 60L + s) * 1_000L
            }
            else -> null
        }
    }

    fun formatMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
