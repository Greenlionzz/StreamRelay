package com.streamrelay.torrent.core.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentFileTreeTest {

    private val sampleFiles = listOf(
        TorrentFileInfo(0, "Collection/Book 1/ch01.m4b", "ch01.m4b", 100_000L, 0L),
        TorrentFileInfo(1, "Collection/Book 1/cover.jpg", "cover.jpg", 5_000L, 100_000L),
        TorrentFileInfo(2, "Collection/Book 2/Disc 1/01.mp3", "01.mp3", 50_000L, 105_000L),
        TorrentFileInfo(3, "Collection/Book 2/Disc 1/02, Part A.mp3", "02, Part A.mp3", 60_000L, 155_000L),
        TorrentFileInfo(4, "Collection/info.nfo", "info.nfo", 500L, 215_000L)
    )

    @Test
    fun `builds nested folders and subfolders with aggregated sizes and counts`() {
        val roots = TorrentFileTree.build(sampleFiles)
        assertEquals(1, roots.size)

        val collection = roots.first() as TorrentFolderNode
        assertEquals("Collection", collection.name)
        assertEquals(5, collection.fileCount)
        assertEquals(215_500L, collection.totalSizeBytes)
        assertEquals(setOf(0, 1, 2, 3, 4), collection.allFileIndices)

        val book1 = collection.children[0] as TorrentFolderNode
        val book2 = collection.children[1] as TorrentFolderNode
        val info = collection.children[2] as TorrentFileNode
        assertEquals("Book 1", book1.name)
        assertEquals(2, book1.fileCount)
        assertEquals(105_000L, book1.totalSizeBytes)
        assertEquals("Book 2", book2.name)
        assertEquals(110_000L, book2.totalSizeBytes)
        assertEquals("info.nfo", info.name)

        val disc1 = book2.children.first() as TorrentFolderNode
        assertEquals("Disc 1", disc1.name)
        assertEquals(setOf(2, 3), disc1.allFileIndices)
        assertTrue(TorrentFileTree.hasFolders(sampleFiles))
        assertFalse(TorrentFileTree.hasFolders(listOf(TorrentFileInfo(0, "single.m4b", "single.m4b", 10L, 0L))))
    }

    @Test
    fun `computes tri-state selection and toggles entire subtrees`() {
        val roots = TorrentFileTree.build(sampleFiles)
        val collection = roots.first() as TorrentFolderNode
        val book2 = collection.children[1] as TorrentFolderNode
        val disc1 = book2.children.first() as TorrentFolderNode

        assertEquals(SelectionState.UNCHECKED, TorrentFileTree.selectionState(collection, emptySet()))
        assertEquals(SelectionState.INDETERMINATE, TorrentFileTree.selectionState(collection, setOf(2)))
        assertEquals(SelectionState.INDETERMINATE, TorrentFileTree.selectionState(disc1, setOf(2)))
        assertEquals(SelectionState.CHECKED, TorrentFileTree.selectionState(disc1, setOf(2, 3)))

        // Toggling indeterminate selects all children in subtree
        val afterSelect = TorrentFileTree.toggleNode(disc1, setOf(2))
        assertEquals(setOf(2, 3), afterSelect)

        // Toggling fully checked unchecks subtree
        val afterUnselect = TorrentFileTree.toggleNode(disc1, setOf(0, 2, 3))
        assertEquals(setOf(0), afterUnselect)
    }

    @Test
    fun `filters audio indices and calculates selected byte size`() {
        val audio = TorrentFileTree.audioIndices(sampleFiles)
        assertEquals(setOf(0, 2, 3), audio)
        assertEquals(210_000L, TorrentFileTree.selectedSizeBytes(sampleFiles, audio))
    }

    @Test
    fun `encodes and decodes paths safely with commas and backslashes`() {
        val raw = listOf(
            "Collection\\Book 2\\Disc 1\\02, Part A.mp3",
            "/Collection/Book 1/ch01.m4b/",
            "Collection/Book 1/ch01.m4b"
        )
        val encoded = TorrentFileTree.encodePaths(raw)
        val decoded = TorrentFileTree.decodePaths(encoded)
        assertEquals(
            setOf(
                "Collection/Book 1/ch01.m4b",
                "Collection/Book 2/Disc 1/02, Part A.mp3"
            ),
            decoded
        )
        assertEquals(emptySet<String>(), TorrentFileTree.decodePaths(""))
    }
}
