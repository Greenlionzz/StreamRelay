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
    val completedAt: Long? = null,
    val engineType: String = ENGINE_TORRENT,
    val selectedFilePaths: String = ""
) {
    companion object {
        const val DEFAULT_THRESHOLD_PERCENT = 5
        const val DEFAULT_CHUNK_SIZE_BYTES = 50L * 1024L * 1024L
        const val ENGINE_TORRENT = "TORRENT"
        const val ENGINE_SEEDR = "SEEDR"
        const val ENGINE_LOCAL = "LOCAL"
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
    val finishedAt: Long? = null,
    val narrator: String = "",
    val seriesName: String? = null,
    val seriesIndex: Float? = null,
    val releaseYear: Int? = null,
    val asin: String? = null,
    val chaptersJson: String = "[]",
    val queueOrder: Int? = null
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
    val addedAt: Long,
    val feedType: String = FEED_TYPE_TORRENT,
    val coverUrl: String? = null,
    val author: String? = null
) {
    companion object {
        const val FEED_TYPE_TORRENT = "TORRENT"
        const val FEED_TYPE_PODCAST = "PODCAST"
    }
}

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
    val bitrateTag: String? = null,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPodcastPlayed: Boolean = false
) {
    val isAbbDetailLink: Boolean
        get() = !link.isNullOrBlank() && link.contains("/abss/", ignoreCase = true)

    val canTransferDirectly: Boolean
        get() = !magnetUri.isNullOrBlank() || isAbbDetailLink

    val isStreamableEpisode: Boolean
        get() = !audioUrl.isNullOrBlank() &&
            (audioUrl.startsWith("http://", ignoreCase = true) || audioUrl.startsWith("https://", ignoreCase = true))
}

@Entity(
    tableName = "collections",
    indices = [Index("name")]
)
data class CollectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "collection_books",
    primaryKeys = ["collectionId", "audiobookId"],
    foreignKeys = [
        ForeignKey(
            entity = CollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collectionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AudiobookEntity::class,
            parentColumns = ["id"],
            childColumns = ["audiobookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("collectionId"), Index("audiobookId")]
)
data class CollectionBookEntity(
    val collectionId: String,
    val audiobookId: String,
    val position: Int,
    val addedAt: Long
)

@Entity(
    tableName = "listen_events",
    indices = [Index("audiobookId"), Index("createdAt")]
)
data class ListenEventEntity(
    @PrimaryKey val id: String,
    val audiobookId: String,
    val bookTitle: String,
    val eventType: String,
    val trackIndex: Int,
    val positionMs: Long,
    val sourceDevice: String = "local",
    val note: String? = null,
    val createdAt: Long
) {
    companion object {
        const val TYPE_PLAY = "PLAY"
        const val TYPE_PAUSE = "PAUSE"
        const val TYPE_SEEK = "SEEK"
        const val TYPE_CHAPTER_CHANGE = "CHAPTER_CHANGE"
        const val TYPE_SLEEP_PAUSE = "SLEEP_PAUSE"
        const val TYPE_SYNC_APPLIED = "SYNC_APPLIED"
        const val TYPE_FINISHED = "FINISHED"
    }
}

@Entity(
    tableName = "listening_sessions",
    primaryKeys = ["dateKey", "audiobookId"],
    indices = [Index("dateKey"), Index("audiobookId")]
)
data class ListeningSessionEntity(
    val dateKey: String,
    val audiobookId: String,
    val secondsListened: Long,
    val updatedAt: Long
)
