package com.streamrelay.torrent.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {

    @Test
    fun `round trips backup json and excludes credentials`() {
        val original = StreamRelayBackup(
            version = 1,
            exportedAt = 1_700_000_000_000L,
            books = listOf(
                BackupBook(
                    id = "b1",
                    title = "Dune",
                    author = "Frank Herbert",
                    narrator = "Scott Brick",
                    seriesName = "Dune",
                    seriesIndex = 1f,
                    releaseYear = 2007,
                    asin = "B002V5D7RU",
                    addedAt = 1_000L
                )
            ),
            bookmarks = listOf(
                BackupBookmark("bm1", "b1", 0, 50_000L, "Great quote", "Note", 2_000L)
            ),
            collections = listOf(
                BackupCollection("c1", "Favorites", "Top listens", 3_000L, 4_000L)
            ),
            collectionBooks = listOf(
                BackupCollectionBook("c1", "b1", 0, 5_000L)
            ),
            rssFeeds = listOf(
                BackupRssFeed("f1", "https://example.com/feed.xml", "My Pod", "podcast", null, "Host", 6_000L)
            ),
            listeningSessions = listOf(
                BackupListeningSession("2026-12-29", "b1", 1200L, 7_000L)
            ),
            settings = BackupSettings(autoPlayNextInSeries = true, yearlyBookGoal = 24, dailyMinutesGoal = 45)
        )

        val encoded = BackupManager.encodeForTest(original)
        assertFalse(encoded.contains("apiHash"))
        assertFalse(encoded.contains("gistToken"))

        val decoded = BackupManager.decodeForTest(encoded)
        assertEquals(original, decoded)
        assertTrue(decoded.settings.autoPlayNextInSeries)
    }
}
