package com.streamrelay.torrent.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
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

@Entity(
    tableName = "audiobooks",
    indices = [Index("shelf"), Index("sourceChatId"), Index("lastPlayedAt"), Index("addedAt")]
)
data class AudiobookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String = "",
    val coverUrl: String? = null,
    val summary: String? = null,
    val genre: String? = null,
    val shelf: String = SHELF_WANT_TO_READ,
    val sourceChatId: Long? = null,
    val taskId: String? = null,
    val infoHash: String? = null,
    /** JSON-encoded List<AudioTrack> containing ordered Telegram chunks per track/chapter. */
    val tracksJson: String = "[]",
    val currentTrackIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val totalSizeBytes: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val addedAt: Long,
    val lastPlayedAt: Long? = null,
    val finishedAt: Long? = null
) {
    val hasPlayableAudio: Boolean
        get() = tracksJson.isNotBlank() && tracksJson != "[]"

    companion object {
        const val SHELF_WANT_TO_READ = "WANT_TO_READ"
        const val SHELF_NOW_PLAYING = "NOW_PLAYING"
        const val SHELF_FINISHED = "FINISHED"
        const val SHELF_CHANNEL = "CHANNEL"
    }
}

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = AudiobookEntity::class,
            parentColumns = ["id"],
            childColumns = ["audiobookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("audiobookId"), Index("createdAt")]
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val audiobookId: String,
    val trackIndex: Int,
    val positionMs: Long,
    val label: String,
    val note: String? = null,
    val createdAt: Long
)

@Entity(
    tableName = "rss_feeds",
    indices = [Index(value = ["url"], unique = true)]
)
data class RssFeedEntity(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val lastFetchedAt: Long? = null,
    val lastError: String? = null,
    val addedAt: Long
)

@Entity(
    tableName = "rss_items",
    foreignKeys = [
        ForeignKey(
            entity = RssFeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feedId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("feedId"), Index("publishedAt")]
)
data class RssItemEntity(
    @PrimaryKey val id: String,
    val feedId: String,
    val title: String,
    val link: String? = null,
    val magnetUri: String? = null,
    val audioUrl: String? = null,
    val summary: String? = null,
    val publishedAt: Long,
    val isRead: Boolean = false,
    val coverUrl: String? = null,
    val author: String? = null,
    val formatTag: String? = null,
    val bitrateTag: String? = null
) {
    val isAbbDetailLink: Boolean
        get() = !link.isNullOrBlank() && link.contains("/abss/", ignoreCase = true)

    val canTransferDirectly: Boolean
        get() = !magnetUri.isNullOrBlank() || isAbbDetailLink
}
