package com.streamrelay.torrent.core.sync

import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkEntity
import com.streamrelay.torrent.data.local.ListeningSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GistSyncMergeTest {

    private fun book(
        id: String,
        title: String,
        author: String = "Author",
        infoHash: String? = null,
        taskId: String? = null,
        shelf: String = AudiobookEntity.SHELF_NOW_PLAYING,
        trackIndex: Int = 0,
        positionMs: Long = 0L,
        durationMs: Long = 3_600_000L,
        speed: Float = 1.0f,
        lastPlayedAt: Long? = null
    ) = AudiobookEntity(
        id = id,
        title = title,
        author = author,
        infoHash = infoHash,
        taskId = taskId,
        shelf = shelf,
        tracksJson = "[{\"fileIndex\":0}]",
        currentTrackIndex = trackIndex,
        positionMs = positionMs,
        durationMs = durationMs,
        playbackSpeed = speed,
        addedAt = 1_000L,
        lastPlayedAt = lastPlayedAt
    )

    @Test
    fun `remote newer progress wins and matches across devices by infoHash`() {
        val local = book(
            id = "local-uuid-1",
            title = "Red Rising",
            infoHash = "AABBCCDD",
            positionMs = 120_000L,
            lastPlayedAt = 10_000L
        )
        val remote = GistSyncPayload(
            updatedAt = 20_000L,
            items = listOf(
                SyncedBookProgress(
                    matchKey = "ih:aabbccdd",
                    infoHash = "aabbccdd",
                    title = "Red Rising",
                    author = "Author",
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    currentTrackIndex = 2,
                    positionMs = 540_000L,
                    durationMs = 3_600_000L,
                    playbackSpeed = 1.5f,
                    updatedAt = 20_000L
                )
            )
        )

        val outcome = GistSyncMerge.merge(listOf(local), emptyList(), remote, nowMs = 30_000L)

        assertEquals(1, outcome.localUpdates.size)
        val (target, winner) = outcome.localUpdates.first()
        assertEquals("local-uuid-1", target.id)
        assertEquals(2, winner.currentTrackIndex)
        assertEquals(540_000L, winner.positionMs)
        assertEquals(1.5f, winner.playbackSpeed)
        assertFalse(outcome.shouldPushRemote)
    }

    @Test
    fun `local newer progress wins and triggers remote push`() {
        val local = book(
            id = "b1",
            title = "Dune",
            author = "Frank Herbert",
            positionMs = 900_000L,
            lastPlayedAt = 50_000L
        )
        val remote = GistSyncPayload(
            updatedAt = 20_000L,
            items = listOf(
                SyncedBookProgress(
                    matchKey = GistSyncMerge.normalizeTitleAuthor("dune", "frank herbert"),
                    title = "Dune",
                    author = "Frank Herbert",
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    positionMs = 300_000L,
                    updatedAt = 20_000L
                )
            )
        )

        val outcome = GistSyncMerge.merge(listOf(local), emptyList(), remote, nowMs = 60_000L)

        assertTrue(outcome.localUpdates.isEmpty())
        assertTrue(outcome.shouldPushRemote)
        assertEquals(900_000L, outcome.mergedPayload.items.first().positionMs)
    }

    @Test
    fun `preserves remote-only books and deduplicates bookmarks`() {
        val local = book(
            id = "b1",
            title = "Project Hail Mary",
            author = "Andy Weir",
            infoHash = "112233",
            positionMs = 50_000L,
            lastPlayedAt = 10_000L
        )
        val localBm = BookmarkEntity(
            id = "bm-1",
            audiobookId = "b1",
            trackIndex = 0,
            positionMs = 50_000L,
            label = "Local",
            createdAt = 10_000L
        )
        val remote = GistSyncPayload(
            updatedAt = 10_000L,
            items = listOf(
                SyncedBookProgress(
                    matchKey = "ih:998877",
                    infoHash = "998877",
                    title = "Another Book",
                    author = "Other",
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    positionMs = 100_000L,
                    updatedAt = 9_000L
                )
            ),
            bookmarks = listOf(
                SyncedBookmark(
                    id = "bm-dup-pos",
                    bookKey = "ih:112233",
                    trackIndex = 0,
                    positionMs = 50_000L,
                    label = "Dup",
                    createdAt = 11_000L
                ),
                SyncedBookmark(
                    id = "bm-new",
                    bookKey = "ih:112233",
                    trackIndex = 1,
                    positionMs = 200_000L,
                    label = "Great quote",
                    note = "Remember this",
                    createdAt = 12_000L
                )
            )
        )

        val outcome = GistSyncMerge.merge(listOf(local), listOf(localBm), remote, nowMs = 15_000L)

        assertEquals(2, outcome.mergedPayload.items.size)
        assertEquals(1, outcome.bookmarksToInsert.size)
        assertEquals("bm-new", outcome.bookmarksToInsert.first().id)
        assertEquals("b1", outcome.bookmarksToInsert.first().audiobookId)
        assertTrue(outcome.shouldPushRemote)
    }

    @Test
    fun `pulls remote cover and author for freshly synced channel book lacking author`() {
        val local = book(
            id = "task:abc",
            title = "The Calamity Club",
            author = "",
            infoHash = null,
            taskId = "other-task-id",
            shelf = AudiobookEntity.SHELF_CHANNEL,
            positionMs = 0L,
            lastPlayedAt = null
        )
        val remote = GistSyncPayload(
            updatedAt = 25_000L,
            items = listOf(
                SyncedBookProgress(
                    matchKey = "ih:deadbeef",
                    infoHash = "deadbeef",
                    title = "The Calamity Club",
                    author = "Kathryn Stockett",
                    coverUrl = "https://is1-ssl.mzstatic.com/cover600x600.jpg",
                    summary = "Great story",
                    genre = "Fiction",
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    positionMs = 420_000L,
                    updatedAt = 25_000L
                )
            )
        )

        val outcome = GistSyncMerge.merge(listOf(local), emptyList(), remote, nowMs = 30_000L)

        assertEquals(1, outcome.localUpdates.size)
        assertEquals(420_000L, outcome.localUpdates.first().second.positionMs)
        assertEquals(1, outcome.metadataUpdates.size)
        assertEquals("https://is1-ssl.mzstatic.com/cover600x600.jpg", outcome.metadataUpdates.first().coverUrl)
        assertEquals("Kathryn Stockett", outcome.metadataUpdates.first().author)
    }

    @Test
    fun `pushes local uploaded cover even before playback begins and fills missing remote cover`() {
        val local = AudiobookEntity(
            id = "task:1",
            title = "Project Hail Mary",
            author = "Andy Weir",
            coverUrl = "https://img/phm.jpg",
            infoHash = "cafebabe",
            taskId = "1",
            shelf = AudiobookEntity.SHELF_WANT_TO_READ,
            tracksJson = "[{\"fileIndex\":0}]",
            addedAt = 1_000L
        )
        val outcomeEmpty = GistSyncMerge.merge(listOf(local), emptyList(), null, nowMs = 2_000L)
        assertTrue(outcomeEmpty.shouldPushRemote)
        assertEquals("https://img/phm.jpg", outcomeEmpty.mergedPayload.items.first().coverUrl)

        val remoteNoCover = GistSyncPayload(
            updatedAt = 5_000L,
            items = listOf(
                SyncedBookProgress(
                    matchKey = "ih:cafebabe",
                    infoHash = "cafebabe",
                    title = "Project Hail Mary",
                    author = "",
                    coverUrl = null,
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    positionMs = 10_000L,
                    updatedAt = 5_000L
                )
            )
        )
        val outcomeFill = GistSyncMerge.merge(listOf(local), emptyList(), remoteNoCover, nowMs = 6_000L)
        assertTrue(outcomeFill.shouldPushRemote)
        assertEquals("https://img/phm.jpg", outcomeFill.mergedPayload.items.first().coverUrl)
        assertEquals("Andy Weir", outcomeFill.mergedPayload.items.first().author)
    }

    @Test
    fun `normalizes bare gist id and full github gist url`() {
        assertEquals(
            "0123456789abcdef0123456789abcdef",
            GistSyncManager.normalizeGistId("0123456789abcdef0123456789abcdef")
        )
        assertEquals(
            "0123456789abcdef0123456789abcdef",
            GistSyncManager.normalizeGistId("https://gist.github.com/Greenlionzz/0123456789abcdef0123456789abcdef/")
        )
        assertEquals("", GistSyncManager.normalizeGistId("   "))
    }

    @Test
    fun `merges daily listening stats keeping max seconds per day and book key`() {
        val local = book(id = "local-1", title = "Dune", infoHash = "aabbcc")
        val localSessions = listOf(
            ListeningSessionEntity("2026-12-29", "local-1", 600L, 10_000L),
            ListeningSessionEntity("2026-12-28", "local-1", 1200L, 9_000L)
        )
        val remote = GistSyncPayload(
            version = 2,
            updatedAt = 20_000L,
            items = listOf(
                SyncedBookProgress(
                    matchKey = "ih:aabbcc",
                    infoHash = "aabbcc",
                    title = "Dune",
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    updatedAt = 10_000L
                )
            ),
            dailyStats = listOf(
                SyncedDailyStat("2026-12-29", "ih:aabbcc", 1800L, 20_000L),
                SyncedDailyStat("2026-12-28", "ih:aabbcc", 300L, 5_000L)
            )
        )

        val outcome = GistSyncMerge.merge(
            localBooks = listOf(local),
            localBookmarks = emptyList(),
            remote = remote,
            nowMs = 30_000L,
            localSessions = localSessions
        )

        assertTrue(outcome.shouldPushRemote)
        assertEquals(1, outcome.sessionsToUpsert.size)
        assertEquals("2026-12-29", outcome.sessionsToUpsert.first().dateKey)
        assertEquals("local-1", outcome.sessionsToUpsert.first().audiobookId)
        assertEquals(1800L, outcome.sessionsToUpsert.first().secondsListened)

        val mergedMap = outcome.mergedPayload.dailyStats.associateBy { it.dateKey }
        assertEquals(1800L, mergedMap["2026-12-29"]?.secondsListened)
        assertEquals(1200L, mergedMap["2026-12-28"]?.secondsListened)
    }

    @Test
    fun `prefers freshest remote entry on duplicate keys and pushes local ahead on equal timestamp`() {
        val local = book(id = "b1", title = "Dune", infoHash = "aabbcc", positionMs = 500_000L, lastPlayedAt = 20_000L)
        val remote = GistSyncPayload(
            updatedAt = 25_000L,
            items = listOf(
                SyncedBookProgress(
                    matchKey = "ih:aabbcc",
                    infoHash = "aabbcc",
                    title = "Dune",
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    positionMs = 100_000L,
                    updatedAt = 10_000L
                ),
                SyncedBookProgress(
                    matchKey = "tk:older-task",
                    infoHash = "aabbcc",
                    title = "Dune",
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    positionMs = 400_000L,
                    updatedAt = 20_000L
                )
            )
        )

        val outcome = GistSyncMerge.merge(listOf(local), emptyList(), remote, nowMs = 30_000L)
        assertTrue(outcome.shouldPushRemote)
        assertTrue(outcome.localUpdates.isEmpty())
    }

    @Test
    fun `tolerates null optional fields in older gist json and throws on corrupt json`() {
        val legacyJson = """
            {
              "version": 1,
              "updatedAt": 1000,
              "items": [{
                "matchKey": "ih:abc",
                "title": "Dune",
                "author": null,
                "narrator": null,
                "chaptersJson": null,
                "shelf": "NOW_PLAYING",
                "positionMs": 12345,
                "playbackSpeed": null,
                "updatedAt": 1000
              }]
            }
        """.trimIndent()
        val parsed = GistSyncManager.parsePayloadOrThrow(legacyJson)
        assertEquals(1, parsed.items.size)
        assertEquals("", parsed.items.first().author)
        assertEquals("[]", parsed.items.first().chaptersJson)
        assertEquals(1.0f, parsed.items.first().playbackSpeed, 0.001f)

        val threw = runCatching { GistSyncManager.parsePayloadOrThrow("{not-valid-json") }.exceptionOrNull()
        assertTrue(threw != null && threw.message!!.contains("remote preserved"))

        val err = GistSyncManager.mapHttpError(403, "update", """{"message":"Resource not accessible by personal access token"}""")
        assertTrue(err.message!!.contains("Resource not accessible by personal access token"))
    }

    @Test
    fun `newer remote title cover and author replace wrong auto-guessed local metadata`() {
        val local = AudiobookEntity(
            id = "task:abc",
            title = "Project Hail Mary Unabridged 64k",
            author = "Wrong Guess",
            coverUrl = "https://wrong/cover.jpg",
            infoHash = "deadbeef",
            taskId = "abc",
            shelf = AudiobookEntity.SHELF_CHANNEL,
            tracksJson = "[{\"fileIndex\":0}]",
            addedAt = 1_000L,
            lastPlayedAt = null
        )
        val remote = GistSyncPayload(
            updatedAt = 50_000L,
            items = listOf(
                SyncedBookProgress(
                    matchKey = "ih:deadbeef",
                    infoHash = "deadbeef",
                    taskId = "abc",
                    title = "Project Hail Mary",
                    author = "Andy Weir",
                    coverUrl = "https://correct/phm.jpg",
                    shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                    positionMs = 180_000L,
                    durationMs = 3_600_000L,
                    updatedAt = 50_000L
                )
            )
        )

        val outcome = GistSyncMerge.merge(listOf(local), emptyList(), remote, nowMs = 60_000L)
        assertEquals(1, outcome.localUpdates.size)
        assertEquals(1, outcome.metadataUpdates.size)
        val meta = outcome.metadataUpdates.first()
        assertTrue(meta.preferRemote)
        assertEquals("Project Hail Mary", meta.title)
        assertEquals("Andy Weir", meta.author)
        assertEquals("https://correct/phm.jpg", meta.coverUrl)
        assertEquals("Project Hail Mary", outcome.mergedPayload.items.first().title)
        assertEquals("Andy Weir", outcome.mergedPayload.items.first().author)
        assertEquals("https://correct/phm.jpg", outcome.mergedPayload.items.first().coverUrl)
    }
}
