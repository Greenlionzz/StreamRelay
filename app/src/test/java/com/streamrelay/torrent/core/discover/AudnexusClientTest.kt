package com.streamrelay.torrent.core.discover

import kotlinx.coroutines.runBlocking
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

    @Test
    fun `parses audible ratings, reviews, and open library fallback with caching`() = runBlocking {
        var calls = 0
        val fakeClient = AudnexusClient { url ->
            calls++
            when {
                url.contains("/catalog/products/B00NYBQKFQ/reviews") -> """
                    {
                      "customer_reviews": [
                        {
                          "title": "Unforgettable",
                          "author_name": "Sara",
                          "body": "<p>Incredible story and narration.</p>",
                          "ratings": {"overall_rating": 5, "performance_rating": 5, "story_rating": 5},
                          "submission_date": "2020-05-10T12:00:00Z"
                        }
                      ]
                    }
                """.trimIndent()
                url.contains("/catalog/products/B00NYBQKFQ") -> """
                    {
                      "product": {
                        "asin": "B00NYBQKFQ",
                        "title": "The Nightingale",
                        "authors": [{"name": "Kristin Hannah"}],
                        "narrators": [{"name": "Polly Stone"}],
                        "publisher_name": "Macmillan Audio",
                        "language": "english",
                        "format_type": "unabridged",
                        "runtime_length_min": 1057,
                        "release_date": "2015-02-03",
                        "publisher_summary": "<p>France, 1939.</p>",
                        "rating": {
                          "num_reviews": 13234,
                          "overall_distribution": {
                            "average_rating": 4.84,
                            "num_ratings": 123271,
                            "num_five_star_ratings": 108050,
                            "num_four_star_ratings": 12064,
                            "num_three_star_ratings": 2170,
                            "num_two_star_ratings": 563,
                            "num_one_star_ratings": 424
                          },
                          "performance_distribution": {"average_rating": 4.85},
                          "story_distribution": {"average_rating": 4.82}
                        }
                      }
                    }
                """.trimIndent()
                url.contains("openlibrary.org/search.json") -> """
                    {
                      "docs": [
                        {
                          "title": "The Nightingale",
                          "ratings_average": 4.49,
                          "ratings_count": 49,
                          "first_publish_year": 2015,
                          "number_of_pages_median": 560,
                          "subject": ["Historical fiction", "Sisters", "France"]
                        }
                      ]
                    }
                """.trimIndent()
                else -> "{}"
            }
        }

        val info = fakeClient.fetchFullBookInfo("The Nightingale", "Kristin Hannah", asin = "B00NYBQKFQ")
        assertNotNull(info)
        assertEquals("Macmillan Audio", info!!.publisher)
        assertEquals("English", info.language)
        assertEquals("Unabridged", info.formatType)
        assertEquals(1057, info.runtimeMinutes)
        assertEquals(4.84, info.rating!!.overallAverage, 0.01)
        assertEquals(4.85, info.rating.performanceAverage!!, 0.01)
        assertEquals(4.82, info.rating.storyAverage!!, 0.01)
        assertEquals(123271, info.rating.numRatings)
        assertEquals(1, info.reviews.size)
        assertEquals("Sara", info.reviews[0].authorName)
        assertEquals("2020-05-10", info.reviews[0].submissionDate)
        assertEquals(560, info.pagesMedian)
        assertEquals(3, info.subjects.size)

        // Second lookup should hit in-memory cache without making new HTTP requests.
        val callsBefore = calls
        val cached = fakeClient.fetchFullBookInfo("The Nightingale", "Kristin Hannah", asin = "B00NYBQKFQ")
        assertEquals(info, cached)
        assertEquals(callsBefore, calls)
    }
}
