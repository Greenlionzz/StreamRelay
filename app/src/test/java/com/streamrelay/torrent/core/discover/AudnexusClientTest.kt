package com.streamrelay.torrent.core.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudnexusClientTest {

    private val client = AudnexusClient { throw AssertionError("Network should not be hit") }

    @Test
    fun `parses audible catalog products json`() {
        val json = """
            {
              "products": [
                {
                  "asin": "B002V5D7RU",
                  "title": "Dune",
                  "authors": [{"name": "Frank Herbert"}],
                  "narrators": [{"name": "Scott Brick"}, {"name": "Simon Vance"}],
                  "series": [{"title": "Dune Saga", "sequence": "Book 1"}],
                  "product_images": {"500": "https://m.media-amazon.com/images/I/dune.jpg"},
                  "release_date": "2007-01-01",
                  "publisher_summary": "<p>Set on the desert planet <b>Arrakis</b>.</p>",
                  "category_ladders": [{"ladder": [{"name": "Science Fiction"}]}]
                }
              ]
            }
        """.trimIndent()

        val items = client.parseAudibleCatalogJson(json)
        assertEquals(1, items.size)
        val dune = items.first()
        assertEquals("Audible", dune.provider)
        assertEquals("B002V5D7RU", dune.asin)
        assertEquals("Frank Herbert", dune.author)
        assertEquals("Scott Brick, Simon Vance", dune.narrator)
        assertEquals("Dune Saga", dune.seriesName)
        assertEquals(1.0f, dune.seriesIndex)
        assertEquals(2007, dune.releaseYear)
        assertEquals("Science Fiction", dune.genre)
        assertEquals("Set on the desert planet Arrakis.", dune.summary)
        assertEquals("https://m.media-amazon.com/images/I/dune.jpg", dune.coverUrl)
    }

    @Test
    fun `parses audnexus book and chapters json`() {
        val bookJson = """
            {
              "asin": "B002V5D7RU",
              "title": "Dune",
              "authors": [{"name": "Frank Herbert"}],
              "narrators": [{"name": "Scott Brick"}],
              "seriesPrimary": {"name": "Dune", "position": "1.5"},
              "releaseDate": "2007-01-01T00:00:00.000Z",
              "genres": [{"name": "Sci-Fi"}],
              "summary": "<p>Spice must flow.</p>",
              "image": "https://img.example.com/dune.jpg"
            }
        """.trimIndent()
        val book = client.parseAudnexusBookJson(bookJson)
        assertNotNull(book)
        assertEquals("Dune", book!!.seriesName)
        assertEquals(1.5f, book.seriesIndex)
        assertEquals("Spice must flow.", book.summary)

        val chaptersJson = """
            {
              "asin": "B002V5D7RU",
              "chapters": [
                {"title": "Opening Credits", "startOffsetMs": 0, "lengthMs": 12000},
                {"title": "Chapter 1", "startOffsetMs": 12000, "lengthMs": 600000}
              ]
            }
        """.trimIndent()
        val chapters = client.parseAudnexusChaptersJson(chaptersJson)
        assertEquals(2, chapters.size)
        assertEquals("Opening Credits", chapters[0].title)
        assertEquals(12_000L, chapters[1].startMs)
        assertEquals(612_000L, chapters[1].endMs)
        assertTrue(chapters.all { it.trackIndex == 0 })
    }
}
