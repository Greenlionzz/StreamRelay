package com.streamrelay.torrent.core.library

import com.streamrelay.torrent.data.local.AudiobookEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryOrganizerTest {

    private fun book(
        id: String,
        title: String,
        author: String = "",
        narrator: String = "",
        seriesName: String? = null,
        seriesIndex: Float? = null,
        genre: String? = null,
        shelf: String = AudiobookEntity.SHELF_WANT_TO_READ,
        playable: Boolean = true
    ) = AudiobookEntity(
        id = id,
        title = title,
        author = author,
        narrator = narrator,
        seriesName = seriesName,
        seriesIndex = seriesIndex,
        genre = genre,
        shelf = shelf,
        tracksJson = if (playable) """[{"title":"Part 1","chatId":1,"messageId":1,"sizeBytes":100}]""" else "[]",
        addedAt = 1_000L
    )

    @Test
    fun `groups series sorted by sequence and computes next book`() {
        val b2 = book("2", "Dune Messiah", seriesName = "Dune", seriesIndex = 2f)
        val b1 = book("1", "Dune", seriesName = "Dune", seriesIndex = 1f, shelf = AudiobookEntity.SHELF_FINISHED)
        val b3 = book("3", "Children of Dune", seriesName = "Dune", seriesIndex = 3f)
        val standalone = book("4", "Standalone")

        val groups = LibraryOrganizer.groupBySeries(listOf(b3, b1, standalone, b2))
        assertEquals(1, groups.size)
        val dune = groups.first()
        assertEquals(listOf("1", "2", "3"), dune.books.map { it.id })
        assertEquals(1, dune.finishedCount)
        assertEquals("2", dune.nextBook?.id)
        assertEquals(1f / 3f, dune.progressFraction, 0.001f)
    }

    @Test
    fun `finds next playable book in series`() {
        val b1 = book("1", "One", seriesName = "Trilogy", seriesIndex = 1f, shelf = AudiobookEntity.SHELF_FINISHED)
        val b2 = book("2", "Two", seriesName = "Trilogy", seriesIndex = 2f, playable = false)
        val b3 = book("3", "Three", seriesName = "Trilogy", seriesIndex = 3f, playable = true)
        val all = listOf(b1, b2, b3)

        assertEquals("3", LibraryOrganizer.findNextInSeries(b1, all)?.id)
        assertNull(LibraryOrganizer.findNextInSeries(b3, all))
    }

    @Test
    fun `groups authors narrators and genres cleanly`() {
        val books = listOf(
            book("1", "Alpha", author = "Alice, Bob", narrator = "Nick", genre = "Sci-Fi"),
            book("2", "Beta", author = "Alice", narrator = "Nick, Nora", genre = "Sci-Fi"),
            book("3", "Gamma", author = "", narrator = "", genre = "History")
        )
        val authors = LibraryOrganizer.groupByAuthor(books)
        assertEquals(listOf("Alice", "Bob", "Unknown Author"), authors.map { it.name })
        assertEquals(2, authors.first { it.name == "Alice" }.books.size)

        val narrators = LibraryOrganizer.groupByNarrator(books)
        assertEquals(listOf("Nick", "Nora"), narrators.map { it.name })

        val genres = LibraryOrganizer.groupByGenre(books)
        assertEquals(listOf("Sci-Fi", "History"), genres.map { it.name })
    }
}
