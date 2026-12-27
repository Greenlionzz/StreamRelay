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
