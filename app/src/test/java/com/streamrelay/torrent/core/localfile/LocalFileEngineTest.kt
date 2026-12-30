package com.streamrelay.torrent.core.localfile

import com.streamrelay.torrent.core.torrent.TorrentRequest
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalFileEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `sorts chapter filenames naturally and derives book query from tags with fallback`() {
        val raw = listOf(
            LocalAudioFileMeta("content://a/10", "Chapter 10.mp3", 100L),
            LocalAudioFileMeta("content://a/2", "Chapter 2.mp3", 100L),
            LocalAudioFileMeta("content://a/1", "Chapter 1.mp3", 100L, album = "Project Hail Mary", author = "Andy Weir", genre = "Sci-Fi", releaseYear = 2021)
        )
        val sorted = LocalAudioMetadataReader.sortNaturally(raw)
        assertEquals(listOf("Chapter 1.mp3", "Chapter 2.mp3", "Chapter 10.mp3"), sorted.map { it.displayName })

        val taggedQuery = LocalAudioMetadataReader.deriveBookQuery(sorted)
        assertEquals("Project Hail Mary", taggedQuery.title)
        assertEquals("Andy Weir", taggedQuery.author)
        assertEquals("Sci-Fi", taggedQuery.genre)
        assertEquals(2021, taggedQuery.releaseYear)

        val untagged = listOf(
            LocalAudioFileMeta("content://b/1", "Dune - Frank Herbert (Unabridged) 64k.m4b", 500L)
        )
        val parsed = LocalAudioMetadataReader.deriveBookQuery(untagged)
        assertTrue(parsed.title.contains("Dune"))
    }

    @Test
    fun `local file engine emits completed contiguous metadata and cleans staged files on cancel`() = runBlocking {
        val stageDir = tempFolder.newFolder("stage")
        val f1 = File(stageDir, "01.mp3").apply { writeBytes(ByteArray(1024)) }
        val f2 = File(stageDir, "02.mp3").apply { writeBytes(ByteArray(2048)) }

        val engine = LocalFileEngine()
        engine.start(
            TorrentRequest(
                taskId = "local-1",
                sourceUri = "${f1.absolutePath}\n${f2.absolutePath}",
                isTorrentFile = false,
                saveDir = stageDir.absolutePath
            )
        )

        val state = engine.observeState("local-1").first()
        assertTrue(state.hasMetadata)
        assertTrue(state.isFinished)
        assertEquals(3072L, state.totalSizeBytes)
        assertEquals(3072L, state.downloadedBytes)
        assertEquals(3072L, state.contiguousBytes)
        assertEquals(2, state.files.size)
        assertEquals(0L, state.files[0].torrentOffset)
        assertEquals(1024L, state.files[1].torrentOffset)
        assertEquals(f1.absolutePath, engine.resolveFilePath("local-1", 0))
        assertEquals(f2.absolutePath, engine.resolveFilePath("local-1", 1))
        assertNull(engine.resolveFilePath("local-1", 5))

        engine.pause("local-1")
        assertTrue(engine.observeState("local-1").first().isPaused)
        engine.resume("local-1")
        assertFalse(engine.observeState("local-1").first().isPaused)

        engine.cancel("local-1", deleteFiles = true)
        assertFalse(f1.exists())
        assertFalse(f2.exists())
    }

    @Test
    fun `sanitizeFileName strips illegal characters and handles empty names`() {
        assertEquals("Book_ Part 1_.m4b", LocalAudioMetadataReader.sanitizeFileName("Book: Part 1?.m4b", 0))
        assertNotNull(LocalAudioMetadataReader.sanitizeFileName("...", 2))
    }
}
