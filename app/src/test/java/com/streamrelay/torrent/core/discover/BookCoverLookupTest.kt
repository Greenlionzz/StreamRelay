package com.streamrelay.torrent.core.discover

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookCoverLookupTest {

    @Test
    fun `ranks exact title and author match first and deduplicates`() = runTest {
        val lookup = BookCoverLookup(
            itunesSearch = { _, _ ->
                listOf(
                    DiscoverBook("1", "Dune Messiah", "Frank Herbert", "https://img/2.jpg", null, "Sci-Fi"),
                    DiscoverBook("2", "Dune", "Frank Herbert", "https://img/1.jpg", "Arrakis", "Sci-Fi"),
                    DiscoverBook("3", "Dune", "Frank Herbert", "https://img/1-dup.jpg", null, "Sci-Fi"),
                    DiscoverBook("4", "Dune", "No Cover", null, null, null)
                )
            },
            openLibraryGet = { error("Should not hit Open Library when iTunes matches") }
        )

        val result = lookup.lookup("Dune.by.Frank.Herbert.[M4B]")
        assertEquals("iTunes", result.sourceLabel)
        assertEquals(2, result.matches.size)
        assertEquals("Dune", result.matches.first().title)
        assertEquals("https://img/1.jpg", result.matches.first().coverUrl)
    }

    @Test
    fun `falls back to open library when itunes returns empty`() = runTest {
        val queriesSeen = mutableListOf<String>()
        val lookup = BookCoverLookup(
            itunesSearch = { q, _ ->
                queriesSeen += q
                emptyList()
            },
            openLibraryGet = {
                """
                {
                  "docs": [
                    {
                      "key": "/works/OL1W",
                      "title": "The Obscure Tale",
                      "author_name": ["Jane Doe"],
                      "cover_i": 123456,
                      "first_publish_year": 1998,
                      "subject": ["Fantasy"]
                    },
                    {
                      "key": "/works/OL2W",
                      "title": "No Cover Edition",
                      "author_name": ["Jane Doe"]
                    }
                  ]
                }
                """.trimIndent()
            }
        )

        val result = lookup.lookup("The.Obscure.Tale.by.Jane.Doe.1998.mp3")
        assertTrue(queriesSeen.contains("The Obscure Tale Jane Doe"))
        assertTrue(queriesSeen.contains("The Obscure Tale"))
        assertEquals("Open Library", result.sourceLabel)
        assertEquals(1, result.matches.size)
        assertEquals("https://covers.openlibrary.org/b/id/123456-L.jpg", result.matches.first().coverUrl)
        assertEquals("Jane Doe", result.matches.first().author)
    }

    @Test
    fun `returns empty result for blank query`() = runTest {
        val lookup = BookCoverLookup(
            itunesSearch = { _, _ -> error("Should not call network") },
            openLibraryGet = { error("Should not call network") }
        )
        val result = lookup.lookup("   ")
        assertTrue(result.matches.isEmpty())
    }
}
