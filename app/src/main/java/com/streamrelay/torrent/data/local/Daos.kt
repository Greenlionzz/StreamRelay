package com.streamrelay.torrent.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TorrentTaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TorrentTaskEntity)

    @Query("SELECT * FROM torrent_tasks WHERE id = :id")
    suspend fun byId(id: String): TorrentTaskEntity?

    @Query("SELECT * FROM torrent_tasks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TorrentTaskEntity>>

    @Query(
        """SELECT * FROM torrent_tasks
           WHERE status NOT IN ('COMPLETED', 'CANCELLED', 'FAILED')
           ORDER BY createdAt ASC"""
    )
    suspend fun activeTasks(): List<TorrentTaskEntity>

    @Query(
        """UPDATE torrent_tasks
           SET status = :status, errorMessage = :errorMessage, updatedAt = :updatedAt
           WHERE id = :id"""
    )
    suspend fun updateStatus(id: String, status: String, errorMessage: String?, updatedAt: Long)

    @Query(
        """UPDATE torrent_tasks
           SET downloadedBytes = :downloadedBytes,
               contiguousBytes = :contiguousBytes,
               totalSizeBytes = :totalSizeBytes,
               updatedAt = :updatedAt
           WHERE id = :id"""
    )
    suspend fun updateDownloadProgress(
        id: String,
        downloadedBytes: Long,
        contiguousBytes: Long,
        totalSizeBytes: Long,
        updatedAt: Long
    )

    @Query(
        """UPDATE torrent_tasks
           SET uploadedBytes = :uploadedBytes,
               uploadedChunkIndices = :uploadedChunkIndices,
               updatedAt = :updatedAt
           WHERE id = :id"""
    )
    suspend fun updateUploadProgress(
        id: String,
        uploadedBytes: Long,
        uploadedChunkIndices: String,
        updatedAt: Long
    )

    @Query(
        """UPDATE torrent_tasks
           SET infoHash = :infoHash,
               name = :name,
               totalSizeBytes = :totalSizeBytes,
               selectedFileIndices = :selectedFileIndices,
               updatedAt = :updatedAt
           WHERE id = :id"""
    )
    suspend fun updateMetadata(
        id: String,
        infoHash: String,
        name: String,
        totalSizeBytes: Long,
        selectedFileIndices: String,
        updatedAt: Long
    )

    @Query(
        """UPDATE torrent_tasks
           SET status = 'COMPLETED',
               completedAt = :completedAt,
               updatedAt = :completedAt,
               errorMessage = NULL
           WHERE id = :id"""
    )
    suspend fun markCompleted(id: String, completedAt: Long)

    @Query("DELETE FROM torrent_tasks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChannelDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(channels: List<ChannelEntity>)

    @Query("SELECT * FROM channels ORDER BY title ASC")
    fun observeAll(): Flow<List<ChannelEntity>>

    @Query("DELETE FROM channels")
    suspend fun clear()
}

@Dao
interface AudiobookDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(book: AudiobookEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(book: AudiobookEntity): Long

    @Query("SELECT * FROM audiobooks WHERE id = :id")
    suspend fun byId(id: String): AudiobookEntity?

    @Query("SELECT * FROM audiobooks WHERE taskId = :taskId LIMIT 1")
    suspend fun byTaskId(taskId: String): AudiobookEntity?

    @Query("SELECT * FROM audiobooks ORDER BY COALESCE(lastPlayedAt, addedAt) DESC")
    fun observeAll(): Flow<List<AudiobookEntity>>

    @Query("SELECT * FROM audiobooks")
    suspend fun getAll(): List<AudiobookEntity>

    @Query(
        """SELECT * FROM audiobooks
           WHERE shelf = :shelf
           ORDER BY COALESCE(lastPlayedAt, finishedAt, addedAt) DESC"""
    )
    fun observeByShelf(shelf: String): Flow<List<AudiobookEntity>>

    @Query("UPDATE audiobooks SET shelf = :shelf, finishedAt = :finishedAt WHERE id = :id")
    suspend fun updateShelf(id: String, shelf: String, finishedAt: Long?)

    @Query(
        """UPDATE audiobooks
           SET currentTrackIndex = :trackIndex,
               positionMs = :positionMs,
               durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END,
               lastPlayedAt = :lastPlayedAt,
               shelf = :shelf,
               finishedAt = CASE WHEN :shelf = 'FINISHED' THEN :lastPlayedAt ELSE finishedAt END
           WHERE id = :id"""
    )
    suspend fun updateProgress(
        id: String,
        trackIndex: Int,
        positionMs: Long,
        durationMs: Long,
        lastPlayedAt: Long,
        shelf: String
    )

    @Query("UPDATE audiobooks SET playbackSpeed = :speed WHERE id = :id")
    suspend fun updateSpeed(id: String, speed: Float)

    @Query(
        """UPDATE audiobooks
           SET tracksJson = :tracksJson,
               totalSizeBytes = :totalSizeBytes,
               sourceChatId = :chatId,
               infoHash = COALESCE(:infoHash, infoHash)
           WHERE id = :id"""
    )
    suspend fun updateTracks(
        id: String,
        tracksJson: String,
        totalSizeBytes: Long,
        chatId: Long,
        infoHash: String?
    )

    @Query(
        """UPDATE audiobooks
           SET title = CASE WHEN :title != '' THEN :title ELSE title END,
               author = CASE WHEN author = '' THEN :author ELSE author END,
               coverUrl = CASE WHEN coverUrl IS NULL OR coverUrl = '' THEN :coverUrl ELSE coverUrl END,
               summary = CASE WHEN summary IS NULL OR summary = '' THEN :summary ELSE summary END,
               genre = CASE WHEN genre IS NULL OR genre = '' THEN :genre ELSE genre END
           WHERE id = :id"""
    )
    suspend fun enrichMetadataIfMissing(
        id: String,
        title: String,
        author: String,
        coverUrl: String?,
        summary: String?,
        genre: String?
    )

    @Query("DELETE FROM audiobooks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface BookmarkDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: BookmarkEntity)

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    suspend fun getAll(): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks WHERE audiobookId = :audiobookId ORDER BY trackIndex ASC, positionMs ASC")
    fun observeForBook(audiobookId: String): Flow<List<BookmarkEntity>>

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface RssDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFeed(feed: RssFeedEntity)

    @Query("SELECT * FROM rss_feeds ORDER BY addedAt DESC")
    fun observeFeeds(): Flow<List<RssFeedEntity>>

    @Query("SELECT * FROM rss_feeds ORDER BY addedAt DESC")
    suspend fun getFeeds(): List<RssFeedEntity>

    @Query("SELECT * FROM rss_feeds WHERE id = :id")
    suspend fun feedById(id: String): RssFeedEntity?

    @Query("UPDATE rss_feeds SET title = :title, lastFetchedAt = :fetchedAt, lastError = :error WHERE id = :id")
    suspend fun updateFeedStatus(id: String, title: String, fetchedAt: Long, error: String?)

    @Query("UPDATE rss_feeds SET lastError = :error, lastFetchedAt = :fetchedAt WHERE id = :id")
    suspend fun updateFeedError(id: String, error: String, fetchedAt: Long)

    @Query("DELETE FROM rss_feeds WHERE id = :id")
    suspend fun deleteFeed(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<RssItemEntity>)

    @Query(
        """UPDATE rss_items
           SET link = COALESCE(:link, link),
               magnetUri = COALESCE(:magnetUri, magnetUri),
               audioUrl = COALESCE(:audioUrl, audioUrl),
               summary = COALESCE(:summary, summary),
               coverUrl = COALESCE(:coverUrl, coverUrl),
               author = COALESCE(:author, author),
               formatTag = COALESCE(:formatTag, formatTag),
               bitrateTag = COALESCE(:bitrateTag, bitrateTag)
           WHERE id = :id"""
    )
    suspend fun updateItemMetadata(
        id: String,
        link: String?,
        magnetUri: String?,
        audioUrl: String?,
        summary: String?,
        coverUrl: String?,
        author: String?,
        formatTag: String?,
        bitrateTag: String?
    )

    @Query("SELECT id FROM rss_items WHERE feedId = :feedId")
    suspend fun existingItemIds(feedId: String): List<String>

    @Query("SELECT * FROM rss_items ORDER BY publishedAt DESC LIMIT 300")
    fun observeAllItems(): Flow<List<RssItemEntity>>

    @Query("UPDATE rss_items SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: String)
}
