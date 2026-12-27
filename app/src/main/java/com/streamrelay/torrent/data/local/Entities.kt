package com.streamrelay.torrent.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "torrent_tasks",
    indices = [Index("status"), Index("targetChatId"), Index("createdAt")]
)
data class TorrentTaskEntity(
    @PrimaryKey val id: String,
    val sourceUri: String,
    val isTorrentFile: Boolean,
    val infoHash: String? = null,
    val name: String,
    val targetChatId: Long,
    val saveDir: String,
    val selectedFileIndices: String = "",
    val thresholdPercent: Int = DEFAULT_THRESHOLD_PERCENT,
    val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES,
    val deleteChunksAfterUpload: Boolean = true,
    val status: String,
    val totalSizeBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val contiguousBytes: Long = 0L,
    val uploadedBytes: Long = 0L,
    val uploadedChunkIndices: String = "",
    val errorMessage: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long? = null
) {
    companion object {
        const val DEFAULT_THRESHOLD_PERCENT = 5
        const val DEFAULT_CHUNK_SIZE_BYTES = 50L * 1024L * 1024L
    }
}

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val chatId: Long,
    val title: String,
    val updatedAt: Long
)
