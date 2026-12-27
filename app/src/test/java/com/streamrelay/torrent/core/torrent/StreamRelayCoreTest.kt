package com.streamrelay.torrent.core.torrent

import com.streamrelay.torrent.core.pipeline.ChunkManifest
import com.streamrelay.torrent.core.pipeline.ChunkManifestCodec
import com.streamrelay.torrent.core.pipeline.TorrentUploadCoordinator
import com.streamrelay.torrent.core.torrent.ContiguousByteTracker.TorrentFileRange
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamRelayCoreTest {

    @Test
    fun `contiguous tracker stops at gap and handles multi-file boundaries`() {
        val tracker = ContiguousByteTracker(
            pieceLength = 100L,
            totalTorrentSize = 320L,
            files = listOf(
                TorrentFileRange(0, 0L, 150L),
                TorrentFileRange(1, 150L, 100L),
                TorrentFileRange(2, 250L, 70L)
            )
        )
        val have = setOf(0, 2)
        val contiguous = tracker.computeContiguousPerFile { it in have }
        val downloaded = tracker.computeDownloadedPerFile { it in have }

        assertEquals(100L, contiguous[0])
        assertEquals(0L, contiguous[1])
        assertEquals(50L, contiguous[2])
        assertEquals(50L, downloaded[1])
        assertEquals(50L, downloaded[2])
    }

    @Test
    fun `threshold computes min of percent and chunk size`() {
        assertEquals(50L, TorrentUploadCoordinator.computeThresholdBytes(1000L, 5, 200L))
        assertEquals(60L, TorrentUploadCoordinator.computeThresholdBytes(2000L, 5, 60L))
        assertEquals(1L, TorrentUploadCoordinator.computeThresholdBytes(10L, 5, 100L))
    }

    @Test
    fun `chunk manifest round trips cleanly`() {
        val manifest = ChunkManifest(
            taskId = "abc",
            fileIndex = 1,
            fileName = "video.mkv",
            fileSizeBytes = 1_000_000L,
            chunkCount = 4,
            chunkIndex = 2,
            chunkOffset = 500_000L,
            chunkSize = 250_000L,
            infoHash = "deadbeef"
        )
        val encoded = ChunkManifestCodec.encode(manifest)
        assertEquals(manifest, ChunkManifestCodec.decode(encoded))
    }

    @Test
    fun `chunk ref encodes and decodes sets stably`() {
        val refs = setOf(ChunkRef(1, 0), ChunkRef(0, 2), ChunkRef(0, 0))
        assertEquals("0:0,0:2,1:0", ChunkRef.encodeSet(refs))
        assertEquals(refs, ChunkRef.decodeSet("0:0,0:2,1:0"))
    }

    @Test
    fun `planChunks starts with threshold size when smaller than chunk size`() {
        val chunks = TorrentUploadCoordinator.planChunks(
            fileSizeBytes = 120L,
            chunkSizeBytes = 50L,
            firstChunkBytes = 25L
        )
        assertEquals(
            listOf(
                TorrentUploadCoordinator.Companion.ChunkRange(0L, 25L),
                TorrentUploadCoordinator.Companion.ChunkRange(25L, 50L),
                TorrentUploadCoordinator.Companion.ChunkRange(75L, 45L)
            ),
            chunks
        )
    }
}
