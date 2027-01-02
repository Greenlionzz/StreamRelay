package com.streamrelay.torrent.core.player

import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.telegram.TelegramClient
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Pure-JVM extractor for embedded chapter markers inside `.m4b` / `.m4a` / `.mp4` audiobooks.
 *
 * Walks only 8- or 16-byte MP4 box headers to skip `mdat` audio payloads and read the `moov`
 * metadata atom directly via random-access byte-range reads (typically ~1–5 MB even for a 1 GB
 * file). Supports both:
 * 1. Nero chapter list (`moov/udta/chpl`) — zero `mdat` reads required.
 * 2. QuickTime / 3GPP chapter text tracks (`moov/trak` referenced by `tref/chap`, or `text`/`sbtl`
 *    handler) — coalesces nearby title reads from `mdat` into minimal range requests.
 */
object M4bChapterExtractor {

    private const val TAG = "M4bChapterExtractor"
    private const val MAX_MOOV_BYTES = 32L * 1024L * 1024L
    private const val MAX_TOP_LEVEL_BOXES = 512
    private const val MAX_CHAPTER_SAMPLES = 1_000
    private const val MAX_SAMPLE_TEXT_BYTES = 4_096
    private const val COALESCE_GAP_BYTES = 64L * 1024L

    private val M4B_EXTENSIONS = setOf("m4b", "m4a", "mp4", "mp4a", "m4r")
    private val M4B_MIME_PREFIXES = setOf(
        "audio/mp4",
        "audio/x-m4b",
        "audio/m4b",
        "audio/x-m4a",
        "audio/m4a",
        "audio/aacp",
        "video/mp4"
    )

    fun isM4bTrack(track: AudioTrack): Boolean {
        val ext = track.fileName.substringAfterLast('.', "").lowercase()
        if (ext in M4B_EXTENSIONS) return true
        val mime = track.mimeType.substringBefore(';').trim().lowercase()
        return mime in M4B_MIME_PREFIXES
    }

    fun isM4bBook(tracks: List<AudioTrack>): Boolean = tracks.any { isM4bTrack(it) }

    /**
     * Reads embedded chapters across all M4B/MP4 tracks of an audiobook stored in Telegram.
     * Leaves the file untouched and never downloads the full audio stream.
     */
    suspend fun extractFromTelegramTracks(
        telegramClient: TelegramClient,
        tracks: List<AudioTrack>,
        sharedCache: SharedChunkCache? = null
    ): List<AudioChapter> {
        val results = mutableListOf<AudioChapter>()
        tracks.forEachIndexed { idx, track ->
            if (!isM4bTrack(track) || track.chunks.isEmpty()) return@forEachIndexed
            val reader = TelegramChunkByteReader(
                telegramClient = telegramClient,
                chunks = track.chunks,
                declaredTotalSize = track.totalSizeBytes,
                readAheadBytes = 512L * 1024L,
                sharedCache = sharedCache
            )
            try {
                val trackChapters = extractChapters(
                    totalSize = reader.totalSize,
                    trackIndex = idx,
                    readRange = { pos, len -> reader.read(pos, len) }
                )
                if (trackChapters.isNotEmpty()) {
                    results.addAll(trackChapters)
                }
            } finally {
                runCatching { reader.close() }
            }
        }
        return results.sortedWith(compareBy({ it.trackIndex }, { it.startMs }))
    }

    /**
     * Pure-JVM entry point for extracting chapters using an arbitrary random-access byte reader.
     */
    suspend fun extractChapters(
        totalSize: Long,
        trackIndex: Int = 0,
        readRange: suspend (position: Long, length: Int) -> ByteArray
    ): List<AudioChapter> {
        if (totalSize < 8L) return emptyList()

        val moovBox = findMoovBox(totalSize, readRange) ?: return emptyList()
        val moovPayloadSize = moovBox.size - moovBox.headerSize
        if (moovPayloadSize <= 0L) return emptyList()
        if (moovPayloadSize > MAX_MOOV_BYTES) {
            throw IOException("MP4 metadata atom (moov) is too large to parse (${moovPayloadSize / (1024 * 1024)} MB)")
        }

        val moovBytes = readExact(moovBox.dataOffset, moovPayloadSize.toInt(), readRange)
        if (moovBytes.size < moovPayloadSize.toInt()) {
            throw IOException("Incomplete moov atom read (${moovBytes.size}/$moovPayloadSize bytes)")
        }

        val durationMs = parseMoovDurationMs(moovBytes)

        // 1. Prefer Nero chapter list (moov/udta/chpl) — self-contained inside moov (no mdat reads).
        val nero = parseNeroChpl(moovBytes, durationMs, trackIndex)
        if (nero.isNotEmpty()) {
            return nero
        }

        // 2. Fall back to QuickTime / 3GPP chapter text track (tref/chap or hdlr text/sbtl).
        return parseQuickTimeChapters(moovBytes, totalSize, durationMs, trackIndex, readRange)
    }

    private data class BoxHeader(
        val offset: Long,
        val size: Long,
        val headerSize: Long,
        val type: String
    ) {
        val dataOffset: Long get() = offset + headerSize
    }

    private suspend fun findMoovBox(
        totalSize: Long,
        readRange: suspend (position: Long, length: Int) -> ByteArray
    ): BoxHeader? {
        var cursor = 0L
        var count = 0
        while (cursor + 8L <= totalSize && count < MAX_TOP_LEVEL_BOXES) {
            count++
            val hdr = readExact(cursor, 8, readRange)
            if (hdr.size < 8) break
            val size32 = readUInt32BE(hdr, 0)
            val type = String(hdr, 4, 4, StandardCharsets.ISO_8859_1)

            val boxSize: Long
            val headerSize: Long
            when (size32) {
                1L -> {
                    if (cursor + 16L > totalSize) break
                    val ext = readExact(cursor + 8L, 8, readRange)
                    if (ext.size < 8) break
                    val large = readInt64BE(ext, 0)
                    if (large < 16L) break
                    boxSize = large
                    headerSize = 16L
                }
                0L -> {
                    boxSize = totalSize - cursor
                    headerSize = 8L
                }
                else -> {
                    if (size32 < 8L) break
                    boxSize = size32
                    headerSize = 8L
                }
            }

            if (type == "moov") {
                val clampedSize = minOf(boxSize, totalSize - cursor)
                return BoxHeader(cursor, clampedSize, headerSize, type)
            }

            val next = cursor + boxSize
            if (next <= cursor || next > totalSize) break
            cursor = next
        }
        return null
    }

    private suspend fun readExact(
        offset: Long,
        length: Int,
        readRange: suspend (position: Long, length: Int) -> ByteArray
    ): ByteArray {
        if (length <= 0) return ByteArray(0)
        val out = ByteArray(length)
        var filled = 0
        while (filled < length) {
            val part = readRange(offset + filled, length - filled)
            if (part.isEmpty()) break
            val copy = minOf(part.size, length - filled)
            System.arraycopy(part, 0, out, filled, copy)
            filled += copy
        }
        return if (filled == length) out else out.copyOf(filled)
    }

    // -----------------------------------------------------------------------
    // In-memory MP4 box traversal helpers (within `moov`)
    // -----------------------------------------------------------------------

    private data class MemBox(val type: String, val dataStart: Int, val end: Int) {
        val dataLength: Int get() = end - dataStart
    }

    private fun iterateChildBoxes(buf: ByteArray, start: Int, end: Int): List<MemBox> {
        val list = mutableListOf<MemBox>()
        var cursor = start
        while (cursor + 8 <= end) {
            val size32 = readUInt32BE(buf, cursor)
            val type = String(buf, cursor + 4, 4, StandardCharsets.ISO_8859_1)
            val boxSize: Long
            val headerSize: Int
            when (size32) {
                1L -> {
                    if (cursor + 16 > end) break
                    val large = readInt64BE(buf, cursor + 8)
                    if (large < 16L) break
                    boxSize = large
                    headerSize = 16
                }
                0L -> {
                    boxSize = (end - cursor).toLong()
                    headerSize = 8
                }
                else -> {
                    if (size32 < 8L) break
                    boxSize = size32
                    headerSize = 8
                }
            }
            val boxEnd = cursor + boxSize
            if (boxEnd > end || boxEnd <= cursor) break
            list.add(MemBox(type, cursor + headerSize, boxEnd.toInt()))
            cursor = boxEnd.toInt()
        }
        return list
    }

    private fun findChild(buf: ByteArray, start: Int, end: Int, targetType: String): MemBox? =
        iterateChildBoxes(buf, start, end).firstOrNull { it.type == targetType }

    private fun findPath(buf: ByteArray, start: Int, end: Int, vararg types: String): MemBox? {
        var curStart = start
        var curEnd = end
        var box: MemBox? = null
        for (t in types) {
            box = findChild(buf, curStart, curEnd, t) ?: return null
            curStart = box.dataStart
            curEnd = box.end
        }
        return box
    }

    // -----------------------------------------------------------------------
    // mvhd duration
    // -----------------------------------------------------------------------

    private fun parseMoovDurationMs(moov: ByteArray): Long {
        val mvhd = findChild(moov, 0, moov.size, "mvhd") ?: return 0L
        if (mvhd.dataLength < 20) return 0L
        val version = moov[mvhd.dataStart].toInt() and 0xFF
        val timescale: Long
        val duration: Long
        if (version == 1) {
            if (mvhd.dataLength < 32) return 0L
            timescale = readUInt32BE(moov, mvhd.dataStart + 20)
            duration = readInt64BE(moov, mvhd.dataStart + 24)
        } else {
            timescale = readUInt32BE(moov, mvhd.dataStart + 12)
            duration = readUInt32BE(moov, mvhd.dataStart + 16)
        }
        if (timescale <= 0L || duration <= 0L) return 0L
        return (duration * 1000L) / timescale
    }

    // -----------------------------------------------------------------------
    // 1. Nero chapters (`moov/udta/chpl`)
    // -----------------------------------------------------------------------

    private fun parseNeroChpl(moov: ByteArray, totalDurationMs: Long, trackIndex: Int): List<AudioChapter> {
        val chpl = findPath(moov, 0, moov.size, "udta", "chpl") ?: return emptyList()
        var pos = chpl.dataStart
        val end = chpl.end
        if (end - pos < 5) return emptyList()

        val version = moov[pos].toInt() and 0xFF
        pos += 4 // version (1) + flags (3)
        if (version == 1) {
            if (end - pos < 5) return emptyList()
            pos += 4 // reserved
        }
        val count = moov[pos].toInt() and 0xFF
        pos += 1
        if (count == 0) return emptyList()

        val raw = mutableListOf<Pair<String, Long>>()
        for (i in 0 until count) {
            if (end - pos < 9) break
            val start100ns = readInt64BE(moov, pos)
            pos += 8
            val titleLen = moov[pos].toInt() and 0xFF
            pos += 1
            if (end - pos < titleLen) break
            val title = String(moov, pos, titleLen, StandardCharsets.UTF_8)
                .trim()
                .ifBlank { "Chapter ${i + 1}" }
            pos += titleLen
            val startMs = (start100ns / 10_000L).coerceAtLeast(0L)
            raw.add(title to startMs)
        }
        return finalizeChapters(raw, totalDurationMs, trackIndex)
    }

    // -----------------------------------------------------------------------
    // 2. QuickTime / 3GPP text chapter track (`tref/chap` -> `hdlr` text/sbtl)
    // -----------------------------------------------------------------------

    private data class TrackMeta(
        val trackId: Long,
        val handlerType: String,
        val chapterRefIds: List<Long>,
        val box: MemBox
    )

    private data class ChapterSample(
        val startMs: Long,
        val durationMs: Long,
        val fileOffset: Long,
        val sizeBytes: Int
    )

    private suspend fun parseQuickTimeChapters(
        moov: ByteArray,
        totalSize: Long,
        totalDurationMs: Long,
        trackIndex: Int,
        readRange: suspend (position: Long, length: Int) -> ByteArray
    ): List<AudioChapter> {
        val traks = iterateChildBoxes(moov, 0, moov.size)
            .filter { it.type == "trak" }
            .mapNotNull { trak ->
                val trackId = parseTrackId(moov, trak) ?: return@mapNotNull null
                val hdlr = findPath(moov, trak.dataStart, trak.end, "mdia", "hdlr")
                val handlerType = if (hdlr != null && hdlr.dataLength >= 12) {
                    String(moov, hdlr.dataStart + 8, 4, StandardCharsets.ISO_8859_1)
                } else {
                    ""
                }
                val chapRefBox = findPath(moov, trak.dataStart, trak.end, "tref", "chap")
                val refs = if (chapRefBox != null) {
                    val out = mutableListOf<Long>()
                    var p = chapRefBox.dataStart
                    while (p + 4 <= chapRefBox.end) {
                        out.add(readUInt32BE(moov, p))
                        p += 4
                    }
                    out
                } else {
                    emptyList()
                }
                TrackMeta(trackId, handlerType, refs, trak)
            }

        if (traks.isEmpty()) return emptyList()

        val referencedIds = traks
            .filter { it.handlerType == "soun" }
            .flatMap { it.chapterRefIds }
            .ifEmpty { traks.flatMap { it.chapterRefIds } }
            .toSet()

        val chapterTrack = traks.firstOrNull {
            it.trackId in referencedIds && (it.handlerType == "text" || it.handlerType == "sbtl")
        } ?: traks.firstOrNull {
            it.handlerType == "text" || it.handlerType == "sbtl"
        } ?: return emptyList()

        val samples = parseTrackSamples(moov, chapterTrack.box, totalSize)
        if (samples.isEmpty()) return emptyList()

        // Coalesce nearby samples so reading all chapter titles takes as few range requests as possible.
        val sortedByOffset = samples.withIndex().sortedBy { it.value.fileOffset }
        val titles = arrayOfNulls<String>(samples.size)

        var groupStart = 0
        while (groupStart < sortedByOffset.size) {
            val first = sortedByOffset[groupStart].value
            val spanStart = first.fileOffset
            var spanEnd = first.fileOffset + first.sizeBytes
            var groupEnd = groupStart + 1

            while (groupEnd < sortedByOffset.size) {
                val candidate = sortedByOffset[groupEnd].value
                val candEnd = candidate.fileOffset + candidate.sizeBytes
                val gap = candidate.fileOffset - spanEnd
                val nextSpanLen = candEnd - spanStart
                if (gap <= COALESCE_GAP_BYTES && nextSpanLen <= 2L * 1024L * 1024L) {
                    spanEnd = maxOf(spanEnd, candEnd)
                    groupEnd++
                } else {
                    break
                }
            }

            val spanLen = (spanEnd - spanStart).toInt()
            val data = try {
                readExact(spanStart, spanLen, readRange)
            } catch (e: Exception) {
                CrashLogger.error(TAG, "Failed reading QuickTime chapter titles at offset=$spanStart len=$spanLen", e)
                return emptyList()
            }

            for (g in groupStart until groupEnd) {
                val indexed = sortedByOffset[g]
                val s = indexed.value
                val rel = (s.fileOffset - spanStart).toInt()
                if (rel >= 0 && rel + 2 <= data.size) {
                    val strLen = ((data[rel].toInt() and 0xFF) shl 8) or (data[rel + 1].toInt() and 0xFF)
                    val available = minOf(strLen, data.size - (rel + 2), maxOf(0, s.sizeBytes - 2))
                    if (available > 0) {
                        val rawTitle = String(data, rel + 2, available, StandardCharsets.UTF_8)
                        titles[indexed.index] = cleanTitle(rawTitle)
                    }
                }
            }

            groupStart = groupEnd
        }

        val raw = samples.mapIndexed { idx, sample ->
            val title = titles[idx]?.takeIf { it.isNotBlank() } ?: "Chapter ${idx + 1}"
            title to sample.startMs
        }
        return finalizeChapters(raw, totalDurationMs, trackIndex)
    }

    private fun parseTrackId(moov: ByteArray, trak: MemBox): Long? {
        val tkhd = findChild(moov, trak.dataStart, trak.end, "tkhd") ?: return null
        if (tkhd.dataLength < 16) return null
        val version = moov[tkhd.dataStart].toInt() and 0xFF
        return if (version == 1) {
            if (tkhd.dataLength < 24) null else readUInt32BE(moov, tkhd.dataStart + 20)
        } else {
            readUInt32BE(moov, tkhd.dataStart + 12)
        }
    }

    private fun parseTrackSamples(moov: ByteArray, trak: MemBox, totalSize: Long): List<ChapterSample> {
        val mdhd = findPath(moov, trak.dataStart, trak.end, "mdia", "mdhd") ?: return emptyList()
        if (mdhd.dataLength < 16) return emptyList()
        val mdhdVer = moov[mdhd.dataStart].toInt() and 0xFF
        val timescale = if (mdhdVer == 1) {
            if (mdhd.dataLength < 24) return emptyList()
            readUInt32BE(moov, mdhd.dataStart + 20)
        } else {
            readUInt32BE(moov, mdhd.dataStart + 12)
        }
        if (timescale <= 0L) return emptyList()

        val stbl = findPath(moov, trak.dataStart, trak.end, "mdia", "minf", "stbl") ?: return emptyList()
        val sampleDurations = parseStts(moov, stbl) ?: return emptyList()
        val sampleSizes = parseStsz(moov, stbl) ?: return emptyList()
        val chunkOffsets = parseChunkOffsets(moov, stbl) ?: return emptyList()
        val stsc = parseStsc(moov, stbl) ?: return emptyList()

        val totalSamples = minOf(sampleDurations.size, sampleSizes.size, MAX_CHAPTER_SAMPLES)
        if (totalSamples == 0 || chunkOffsets.isEmpty() || stsc.isEmpty()) return emptyList()

        val out = mutableListOf<ChapterSample>()
        var timeCursor = 0L
        var sampleIdx = 0

        for (chunkIdx in chunkOffsets.indices) {
            if (sampleIdx >= totalSamples) break
            val chunkNumber = chunkIdx + 1 // 1-based in MP4 spec
            val entry = stsc.lastOrNull { it.firstChunk <= chunkNumber } ?: stsc.first()
            var offsetInChunk = chunkOffsets[chunkIdx]

            for (s in 0 until entry.samplesPerChunk) {
                if (sampleIdx >= totalSamples) break
                val size = sampleSizes[sampleIdx]
                val dur = sampleDurations[sampleIdx]
                val startMs = (timeCursor * 1000L) / timescale
                val durMs = (dur * 1000L) / timescale

                if (size in 2..MAX_SAMPLE_TEXT_BYTES && offsetInChunk >= 0L && offsetInChunk + size <= totalSize) {
                    out.add(
                        ChapterSample(
                            startMs = startMs.coerceAtLeast(0L),
                            durationMs = durMs.coerceAtLeast(0L),
                            fileOffset = offsetInChunk,
                            sizeBytes = size
                        )
                    )
                }
                offsetInChunk += size.toLong()
                timeCursor += dur
                sampleIdx++
            }
        }
        return out
    }

    private fun parseStts(moov: ByteArray, stbl: MemBox): LongArray? {
        val stts = findChild(moov, stbl.dataStart, stbl.end, "stts") ?: return null
        var pos = stts.dataStart
        if (stts.end - pos < 8) return null
        pos += 4 // version + flags
        val entryCount = readUInt32BE(moov, pos).toInt()
        pos += 4
        val list = ArrayList<Long>()
        for (i in 0 until entryCount) {
            if (stts.end - pos < 8 || list.size >= MAX_CHAPTER_SAMPLES) break
            val count = readUInt32BE(moov, pos)
            val delta = readUInt32BE(moov, pos + 4)
            pos += 8
            val capped = minOf(count, (MAX_CHAPTER_SAMPLES - list.size).toLong()).toInt()
            repeat(capped) { list.add(delta) }
        }
        return list.toLongArray()
    }

    private fun parseStsz(moov: ByteArray, stbl: MemBox): IntArray? {
        val stsz = findChild(moov, stbl.dataStart, stbl.end, "stsz") ?: return null
        var pos = stsz.dataStart
        if (stsz.end - pos < 12) return null
        pos += 4 // version + flags
        val uniformSize = readUInt32BE(moov, pos).toInt()
        pos += 4
        val count = readUInt32BE(moov, pos).toInt()
        pos += 4
        val capped = minOf(count.coerceAtLeast(0), MAX_CHAPTER_SAMPLES)
        if (uniformSize > 0) return IntArray(capped) { uniformSize }
        val sizes = IntArray(capped)
        var actual = 0
        for (i in 0 until capped) {
            if (stsz.end - pos < 4) break
            sizes[i] = readUInt32BE(moov, pos).toInt()
            pos += 4
            actual++
        }
        return if (actual == capped) sizes else sizes.copyOf(actual)
    }

    private data class StscEntry(val firstChunk: Int, val samplesPerChunk: Int)

    private fun parseStsc(moov: ByteArray, stbl: MemBox): List<StscEntry>? {
        val stsc = findChild(moov, stbl.dataStart, stbl.end, "stsc") ?: return null
        var pos = stsc.dataStart
        if (stsc.end - pos < 8) return null
        pos += 4 // version + flags
        val count = readUInt32BE(moov, pos).toInt()
        pos += 4
        val entries = mutableListOf<StscEntry>()
        for (i in 0 until count) {
            if (stsc.end - pos < 12) break
            val firstChunk = readUInt32BE(moov, pos).toInt()
            val samplesPerChunk = readUInt32BE(moov, pos + 4).toInt()
            pos += 12 // skip sample_description_index
            if (firstChunk > 0 && samplesPerChunk > 0) {
                entries.add(StscEntry(firstChunk, samplesPerChunk))
            }
        }
        return entries.sortedBy { it.firstChunk }
    }

    private fun parseChunkOffsets(moov: ByteArray, stbl: MemBox): LongArray? {
        val stco = findChild(moov, stbl.dataStart, stbl.end, "stco")
        if (stco != null) {
            var pos = stco.dataStart
            if (stco.end - pos < 8) return null
            pos += 4
            val count = readUInt32BE(moov, pos).toInt().coerceAtLeast(0)
            pos += 4
            val capped = minOf(count, MAX_CHAPTER_SAMPLES)
            val offsets = LongArray(capped)
            var actual = 0
            for (i in 0 until capped) {
                if (stco.end - pos < 4) break
                offsets[i] = readUInt32BE(moov, pos)
                pos += 4
                actual++
            }
            return if (actual == capped) offsets else offsets.copyOf(actual)
        }

        val co64 = findChild(moov, stbl.dataStart, stbl.end, "co64") ?: return null
        var pos = co64.dataStart
        if (co64.end - pos < 8) return null
        pos += 4
        val count = readUInt32BE(moov, pos).toInt().coerceAtLeast(0)
        pos += 4
        val capped = minOf(count, MAX_CHAPTER_SAMPLES)
        val offsets = LongArray(capped)
        var actual = 0
        for (i in 0 until capped) {
            if (co64.end - pos < 8) break
            offsets[i] = readInt64BE(moov, pos)
            pos += 8
            actual++
        }
        return if (actual == capped) offsets else offsets.copyOf(actual)
    }

    private fun finalizeChapters(
        raw: List<Pair<String, Long>>,
        totalDurationMs: Long,
        trackIndex: Int
    ): List<AudioChapter> {
        if (raw.isEmpty()) return emptyList()
        val sorted = raw.sortedBy { it.second }
        return sorted.mapIndexed { idx, (title, startMs) ->
            val nextStart = sorted.getOrNull(idx + 1)?.second
            val lengthMs = when {
                nextStart != null -> (nextStart - startMs).coerceAtLeast(0L)
                totalDurationMs > startMs -> (totalDurationMs - startMs).coerceAtLeast(0L)
                else -> 0L
            }
            AudioChapter(
                title = title,
                startMs = startMs,
                lengthMs = lengthMs,
                trackIndex = trackIndex
            )
        }
    }

    private fun cleanTitle(raw: String): String =
        raw.replace(Regex("[\\u0000-\\u001F]+"), " ").trim()

    private fun readUInt32BE(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFFL) shl 24) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 8) or
            (buf[offset + 3].toLong() and 0xFFL)

    private fun readInt64BE(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFFL) shl 56) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 48) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 40) or
            ((buf[offset + 3].toLong() and 0xFFL) shl 32) or
            ((buf[offset + 4].toLong() and 0xFFL) shl 24) or
            ((buf[offset + 5].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 6].toLong() and 0xFFL) shl 8) or
            (buf[offset + 7].toLong() and 0xFFL)
}
