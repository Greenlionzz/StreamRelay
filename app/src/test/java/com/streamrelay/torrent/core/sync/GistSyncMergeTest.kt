package com.streamrelay.torrent.core.sync

import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkEntity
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
}
