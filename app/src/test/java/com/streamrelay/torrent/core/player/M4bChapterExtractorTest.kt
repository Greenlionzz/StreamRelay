package com.streamrelay.torrent.core.player

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M4bChapterExtractorTest {

    @Test
    fun `isM4bTrack detects m4b m4a and mp4 mime types but not mp3`() {
        assertTrue(isTrack("book.m4b", "audio/octet-stream"))
        assertTrue(isTrack("BOOK.M4B", "audio/mpeg"))
        assertTrue(isTrack("part1.m4a", "audio/mpeg"))
        assertTrue(isTrack("audio.bin", "audio/mp4"))
        assertTrue(isTrack("audio.bin", "audio/x-m4b; codecs=mp4a.40.2"))
        assertFalse(isTrack("book.mp3", "audio/mpeg"))
        assertFalse(isTrack("book.flac", "audio/flac"))
    }

    @Test
    fun `extracts faststart Nero chpl v1 chapters without reading mdat`() = runTest {
        val ftyp = box("ftyp", "M4B ".toByteArray() + ByteArray(8))
        val chpl = buildChplV1(
            listOf(
                "Opening" to 0L,
                "Chapter One" to 125_000L,
                "Finale" to 400_000L
            )
        )
        val moov = box(
            "moov",
            buildMvhdV0(timescale = 1000, duration = 600_000L) +
                box("udta", chpl)
        )
        val mdatPayload = ByteArray(1024) { 0x5A }
        val mdat = box("mdat", mdatPayload)
        val file = ftyp + moov + mdat
        val mdatDataStart = (ftyp.size + moov.size + 8).toLong()

        val chapters = M4bChapterExtractor.extractChapters(
            totalSize = file.size.toLong(),
            readRange = { pos, len ->
                assertTrue("Should never read mdat payload (pos=$pos)", pos < mdatDataStart)
                slice(file, pos, len)
            }
        )

        assertEquals(3, chapters.size)
        assertEquals("Opening", chapters[0].title)
        assertEquals(0L, chapters[0].startMs)
        assertEquals(125_000L, chapters[0].lengthMs)
        assertEquals("Chapter One", chapters[1].title)
        assertEquals(125_000L, chapters[1].startMs)
        assertEquals(275_000L, chapters[1].lengthMs)
        assertEquals("Finale", chapters[2].title)
        assertEquals(400_000L, chapters[2].startMs)
        assertEquals(200_000L, chapters[2].lengthMs)
    }

    @Test
    fun `skips 64-bit largesize mdat to read trailing moov`() = runTest {
        val ftyp = box("ftyp", "M4B ".toByteArray() + ByteArray(4))
        val fakeMdatPayloadLen = 2_000_000L
        val mdatTotalSize = 16L + fakeMdatPayloadLen
        val mdatHeader = largeBoxHeader("mdat", mdatTotalSize)

        val chpl = buildChplV1(
            listOf(
                "Prologue" to 0L,
                "Act I" to 90_000L
            )
        )
        val moov = box(
            "moov",
            buildMvhdV0(timescale = 1000, duration = 200_000L) +
                box("udta", chpl)
        )

        val moovStart = ftyp.size.toLong() + mdatTotalSize
        val totalSize = moovStart + moov.size.toLong()
        val mdatPayloadStart = ftyp.size.toLong() + 16L

        val chapters = M4bChapterExtractor.extractChapters(
            totalSize = totalSize,
            readRange = { pos, len ->
                // Verify we never try to read inside the 2 MB fake mdat body.
                if (pos >= mdatPayloadStart && pos < moovStart) {
                    throw AssertionError("Read inside mdat payload at pos=$pos len=$len")
                }
                when {
                    pos < ftyp.size -> slice(ftyp, pos, len)
                    pos >= ftyp.size && pos < mdatPayloadStart -> slice(mdatHeader, pos - ftyp.size, len)
                    pos >= moovStart -> slice(moov, pos - moovStart, len)
                    else -> ByteArray(0)
                }
            }
        )

        assertEquals(2, chapters.size)
        assertEquals("Prologue", chapters[0].title)
        assertEquals(0L, chapters[0].startMs)
        assertEquals("Act I", chapters[1].title)
        assertEquals(90_000L, chapters[1].startMs)
        assertEquals(110_000L, chapters[1].lengthMs)
    }

    @Test
    fun `extracts QuickTime tref-chap text track chapters with stco`() = runTest {
        val ftyp = box("ftyp", "M4B ".toByteArray() + ByteArray(4))
        val sample1 = qtTextSample("Part 1: Arrival")
        val sample2 = qtTextSample("Part 2: Departure")
        val sample3 = qtTextSample("Epilogue")
        val mdatPayload = sample1 + sample2 + sample3
        val mdat = box("mdat", mdatPayload)

        val mdatDataOffset = (ftyp.size + 8).toLong()
        val o1 = mdatDataOffset
        val o2 = o1 + sample1.size
        val o3 = o2 + sample2.size

        val audioTrak = box(
            "trak",
            buildTkhdV0(trackId = 1) +
                box("tref", box("chap", u32(2))) +
                box("mdia", buildHdlr("soun"))
        )
        val textTrak = buildTextTrak(
            trackId = 2,
            timescale = 1000,
            durations = listOf(60_000L, 120_000L, 30_000L),
            sizes = listOf(sample1.size, sample2.size, sample3.size),
            chunkOffsets = listOf(o1, o2, o3),
            useCo64 = false
        )
        val moov = box(
            "moov",
            buildMvhdV0(timescale = 1000, duration = 210_000L) + audioTrak + textTrak
        )

        val file = ftyp + mdat + moov
        var readCalls = 0
        val chapters = M4bChapterExtractor.extractChapters(
            totalSize = file.size.toLong(),
            readRange = { pos, len ->
                if (pos >= mdatDataOffset && pos < mdatDataOffset + mdatPayload.size) {
                    readCalls++
                }
                slice(file, pos, len)
            }
        )

        // All three nearby text samples should coalesce into a single range read.
        assertEquals(1, readCalls)
        assertEquals(3, chapters.size)
        assertEquals("Part 1: Arrival", chapters[0].title)
        assertEquals(0L, chapters[0].startMs)
        assertEquals(60_000L, chapters[0].lengthMs)
        assertEquals("Part 2: Departure", chapters[1].title)
        assertEquals(60_000L, chapters[1].startMs)
        assertEquals(120_000L, chapters[1].lengthMs)
        assertEquals("Epilogue", chapters[2].title)
        assertEquals(180_000L, chapters[2].startMs)
        assertEquals(30_000L, chapters[2].lengthMs)
    }

    @Test
    fun `extracts QuickTime chapter track using co64 offsets`() = runTest {
        val ftyp = box("ftyp", "M4B ".toByteArray() + ByteArray(4))
        val s1 = qtTextSample("Intro")
        val s2 = qtTextSample("End")
        val mdat = box("mdat", s1 + s2)
        val dataStart = (ftyp.size + 8).toLong()

        val textTrak = buildTextTrak(
            trackId = 2,
            timescale = 1000,
            durations = listOf(45_000L, 15_000L),
            sizes = listOf(s1.size, s2.size),
            chunkOffsets = listOf(dataStart, dataStart + s1.size),
            useCo64 = true
        )
        val moov = box(
            "moov",
            buildMvhdV0(timescale = 1000, duration = 60_000L) + textTrak
        )
        val file = ftyp + mdat + moov

        val chapters = M4bChapterExtractor.extractChapters(
            totalSize = file.size.toLong(),
            readRange = { pos, len -> slice(file, pos, len) }
        )

        assertEquals(2, chapters.size)
        assertEquals("Intro", chapters[0].title)
        assertEquals(0L, chapters[0].startMs)
        assertEquals("End", chapters[1].title)
        assertEquals(45_000L, chapters[1].startMs)
        assertEquals(15_000L, chapters[1].lengthMs)
    }

    @Test
    fun `returns empty list when m4b has no embedded chapters`() = runTest {
        val ftyp = box("ftyp", "M4B ".toByteArray() + ByteArray(4))
        val moov = box(
            "moov",
            buildMvhdV0(timescale = 1000, duration = 120_000L) +
                box("trak", buildTkhdV0(1) + box("mdia", buildHdlr("soun")))
        )
        val file = ftyp + moov + box("mdat", ByteArray(64))

        val chapters = M4bChapterExtractor.extractChapters(
            totalSize = file.size.toLong(),
            readRange = { pos, len -> slice(file, pos, len) }
        )
        assertTrue(chapters.isEmpty())
    }

    // --- Test binary builders ---

    private fun isTrack(name: String, mime: String) = AudioTrack(
        fileIndex = 0,
        title = name,
        fileName = name,
        mimeType = mime,
        totalSizeBytes = 100L,
        chunks = emptyList()
    ).let { M4bChapterExtractor.isM4bTrack(it) }

    private fun slice(src: ByteArray, pos: Long, len: Int): ByteArray {
        if (pos < 0 || pos >= src.size) return ByteArray(0)
        val start = pos.toInt()
        val end = minOf(src.size, start + len)
        return src.copyOfRange(start, end)
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(8 + payload.size)
        out.putInt(8 + payload.size)
        out.put(type.toByteArray(StandardCharsets.ISO_8859_1))
        out.put(payload)
        return out.array()
    }

    private fun largeBoxHeader(type: String, largeSize: Long): ByteArray {
        val out = ByteBuffer.allocate(16)
        out.putInt(1)
        out.put(type.toByteArray(StandardCharsets.ISO_8859_1))
        out.putLong(largeSize)
        return out.array()
    }

    private fun u32(v: Int): ByteArray = ByteBuffer.allocate(4).putInt(v).array()

    private fun buildMvhdV0(timescale: Int, duration: Long): ByteArray {
        val bb = ByteBuffer.allocate(100)
        bb.putInt(0) // version 0 + flags
        bb.putInt(0) // creation
        bb.putInt(0) // modification
        bb.putInt(timescale)
        bb.putInt(duration.toInt())
        return box("mvhd", bb.array())
    }

    private fun buildTkhdV0(trackId: Int): ByteArray {
        val bb = ByteBuffer.allocate(84)
        bb.putInt(0) // version 0 + flags
        bb.putInt(0) // creation
        bb.putInt(0) // modification
        bb.putInt(trackId)
        return box("tkhd", bb.array())
    }

    private fun buildHdlr(handlerType: String): ByteArray {
        val bb = ByteBuffer.allocate(24)
        bb.putInt(0) // version + flags
        bb.putInt(0) // pre_defined
        bb.put(handlerType.toByteArray(StandardCharsets.ISO_8859_1))
        return box("hdlr", bb.array())
    }

    private fun buildChplV1(entries: List<Pair<String, Long>>): ByteArray {
        val baos = ByteArrayOutputStream()
        baos.write(byteArrayOf(1, 0, 0, 0)) // version 1 + flags
        baos.write(ByteArray(4)) // reserved
        baos.write(entries.size and 0xFF)
        for ((title, startMs) in entries) {
            val start100ns = startMs * 10_000L
            baos.write(ByteBuffer.allocate(8).putLong(start100ns).array())
            val titleBytes = title.toByteArray(StandardCharsets.UTF_8)
            baos.write(titleBytes.size and 0xFF)
            baos.write(titleBytes)
        }
        return box("chpl", baos.toByteArray())
    }

    private fun qtTextSample(title: String): ByteArray {
        val bytes = title.toByteArray(StandardCharsets.UTF_8)
        val bb = ByteBuffer.allocate(2 + bytes.size)
        bb.putShort(bytes.size.toShort())
        bb.put(bytes)
        return bb.array()
    }

    private fun buildTextTrak(
        trackId: Int,
        timescale: Int,
        durations: List<Long>,
        sizes: List<Int>,
        chunkOffsets: List<Long>,
        useCo64: Boolean
    ): ByteArray {
        val mdhd = ByteBuffer.allocate(24).apply {
            putInt(0) // version 0 + flags
            putInt(0) // creation
            putInt(0) // modification
            putInt(timescale)
            putInt(durations.sum().toInt())
        }.let { box("mdhd", it.array()) }

        val stts = ByteBuffer.allocate(8 + durations.size * 8).apply {
            putInt(0)
            putInt(durations.size)
            durations.forEach { d ->
                putInt(1)
                putInt(d.toInt())
            }
        }.let { box("stts", it.array()) }

        val stsz = ByteBuffer.allocate(12 + sizes.size * 4).apply {
            putInt(0)
            putInt(0) // variable sizes
            putInt(sizes.size)
            sizes.forEach { putInt(it) }
        }.let { box("stsz", it.array()) }

        val stsc = ByteBuffer.allocate(20).apply {
            putInt(0)
            putInt(1) // 1 entry
            putInt(1) // first chunk 1
            putInt(1) // 1 sample per chunk
            putInt(1) // sample desc idx
        }.let { box("stsc", it.array()) }

        val offsetsBox = if (useCo64) {
            ByteBuffer.allocate(8 + chunkOffsets.size * 8).apply {
                putInt(0)
                putInt(chunkOffsets.size)
                chunkOffsets.forEach { putLong(it) }
            }.let { box("co64", it.array()) }
        } else {
            ByteBuffer.allocate(8 + chunkOffsets.size * 4).apply {
                putInt(0)
                putInt(chunkOffsets.size)
                chunkOffsets.forEach { putInt(it.toInt()) }
            }.let { box("stco", it.array()) }
        }

        val stbl = box("stbl", stts + stsz + stsc + offsetsBox)
        val minf = box("minf", stbl)
        val mdia = box("mdia", mdhd + buildHdlr("text") + minf)
        return box("trak", buildTkhdV0(trackId) + mdia)
    }
}
