package com.streamrelay.torrent.core.backup

import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkDao
import com.streamrelay.torrent.data.local.BookmarkEntity
import com.streamrelay.torrent.data.local.CollectionBookEntity
import com.streamrelay.torrent.data.local.CollectionDao
import com.streamrelay.torrent.data.local.CollectionEntity
import com.streamrelay.torrent.data.local.ListeningSessionDao
import com.streamrelay.torrent.data.local.ListeningSessionEntity
import com.streamrelay.torrent.data.local.RssDao
import com.streamrelay.torrent.data.local.RssFeedEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class BackupBook(
    val id: String,
    val title: String,
    val author: String = "",
    val narrator: String = "",
    val seriesName: String? = null,
    val seriesIndex: Float? = null,
    val releaseYear: Int? = null,
    val asin: String? = null,
    val coverUrl: String? = null,
    val summary: String? = null,
    val genre: String? = null,
    val shelf: String = AudiobookEntity.SHELF_WANT_TO_READ,
    val sourceChatId: Long? = null,
    val taskId: String? = null,
    val infoHash: String? = null,
    val tracksJson: String = "[]",
    val chaptersJson: String = "[]",
    val currentTrackIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val totalSizeBytes: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val queueOrder: Int? = null,
    val addedAt: Long,
    val lastPlayedAt: Long? = null,
    val finishedAt: Long? = null
)

@Serializable
data class BackupBookmark(
    val id: String,
    val audiobookId: String,
    val trackIndex: Int,
    val positionMs: Long,
    val label: String,
    val note: String? = null,
    val createdAt: Long
)

@Serializable
data class BackupCollection(
    val id: String,
    val name: String,
    val description: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class BackupCollectionBook(
    val collectionId: String,
    val audiobookId: String,
    val position: Int,
    val addedAt: Long
)

@Serializable
data class BackupRssFeed(
    val id: String,
    val url: String,
    val title: String,
    val feedType: String = RssFeedEntity.FEED_TYPE_TORRENT,
    val coverUrl: String? = null,
    val author: String? = null,
    val addedAt: Long
)

@Serializable
data class BackupListeningSession(
    val dateKey: String,
    val audiobookId: String,
    val secondsListened: Long,
    val updatedAt: Long
)

@Serializable
data class BackupSettings(
    val smartRewindEnabled: Boolean = true,
    val skipSilenceEnabled: Boolean = false,
    val volumeBoostEnabled: Boolean = false,
    val skipBackSeconds: Int = 15,
    val skipForwardSeconds: Int = 30,
    val autoSleepEnabled: Boolean = false,
    val autoSleepStartMinute: Int = 22 * 60 + 30,
    val autoSleepEndMinute: Int = 6 * 60,
    val autoSleepDurationMinutes: Int = 20,
    val sleepRewindSeconds: Int = 30,
    val autoPlayNextInSeries: Boolean = true,
    val yearlyBookGoal: Int = 12,
    val dailyMinutesGoal: Int = 30
)

/** Versioned local JSON backup — explicitly excludes Telegram credentials and GitHub PAT token. */
@Serializable
data class StreamRelayBackup(
    val version: Int = 1,
    val exportedAt: Long = 0L,
    val books: List<BackupBook> = emptyList(),
    val bookmarks: List<BackupBookmark> = emptyList(),
    val collections: List<BackupCollection> = emptyList(),
    val collectionBooks: List<BackupCollectionBook> = emptyList(),
    val rssFeeds: List<BackupRssFeed> = emptyList(),
    val listeningSessions: List<BackupListeningSession> = emptyList(),
    val settings: BackupSettings = BackupSettings()
)

data class BackupRestoreSummary(
    val booksRestored: Int,
    val bookmarksRestored: Int,
    val collectionsRestored: Int,
    val feedsRestored: Int
)

class BackupManager(
    private val audiobookDao: AudiobookDao,
    private val bookmarkDao: BookmarkDao,
    private val collectionDao: CollectionDao,
    private val rssDao: RssDao,
    private val listeningSessionDao: ListeningSessionDao,
    private val appPreferences: AppPreferences
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun exportJson(): String = withContext(Dispatchers.IO) {
        val prefs = appPreferences.prefs.first()
        val now = System.currentTimeMillis()
        val backup = StreamRelayBackup(
            version = 1,
            exportedAt = now,
            books = audiobookDao.getAll().map {
                BackupBook(
                    id = it.id,
                    title = it.title,
                    author = it.author,
                    narrator = it.narrator,
                    seriesName = it.seriesName,
                    seriesIndex = it.seriesIndex,
                    releaseYear = it.releaseYear,
                    asin = it.asin,
                    coverUrl = it.coverUrl,
                    summary = it.summary,
                    genre = it.genre,
                    shelf = it.shelf,
                    sourceChatId = it.sourceChatId,
                    taskId = it.taskId,
                    infoHash = it.infoHash,
                    tracksJson = it.tracksJson,
                    chaptersJson = it.chaptersJson,
                    currentTrackIndex = it.currentTrackIndex,
                    positionMs = it.positionMs,
                    durationMs = it.durationMs,
                    totalSizeBytes = it.totalSizeBytes,
                    playbackSpeed = it.playbackSpeed,
                    queueOrder = it.queueOrder,
                    addedAt = it.addedAt,
                    lastPlayedAt = it.lastPlayedAt,
                    finishedAt = it.finishedAt
                )
            },
            bookmarks = bookmarkDao.getAll().map {
                BackupBookmark(it.id, it.audiobookId, it.trackIndex, it.positionMs, it.label, it.note, it.createdAt)
            },
            collections = collectionDao.getCollections().map {
                BackupCollection(it.id, it.name, it.description, it.createdAt, it.updatedAt)
            },
            collectionBooks = collectionDao.getAllCollectionBooks().map {
                BackupCollectionBook(it.collectionId, it.audiobookId, it.position, it.addedAt)
            },
            rssFeeds = rssDao.getFeeds().map {
                BackupRssFeed(it.id, it.url, it.title, it.feedType, it.coverUrl, it.author, it.addedAt)
            },
            listeningSessions = listeningSessionDao.getAll().map {
                BackupListeningSession(it.dateKey, it.audiobookId, it.secondsListened, it.updatedAt)
            },
            settings = BackupSettings(
                smartRewindEnabled = prefs.smartRewindEnabled,
                skipSilenceEnabled = prefs.skipSilenceEnabled,
                volumeBoostEnabled = prefs.volumeBoostEnabled,
                skipBackSeconds = prefs.skipBackSeconds,
                skipForwardSeconds = prefs.skipForwardSeconds,
                autoSleepEnabled = prefs.autoSleepEnabled,
                autoSleepStartMinute = prefs.autoSleepStartMinute,
                autoSleepEndMinute = prefs.autoSleepEndMinute,
                autoSleepDurationMinutes = prefs.autoSleepDurationMinutes,
                sleepRewindSeconds = prefs.sleepRewindSeconds,
                autoPlayNextInSeries = prefs.autoPlayNextInSeries,
                yearlyBookGoal = prefs.yearlyBookGoal,
                dailyMinutesGoal = prefs.dailyMinutesGoal
            )
        )
        appPreferences.recordBackupTimestamp(now)
        json.encodeToString(backup)
    }

    /** Merges a JSON backup into local Room & preferences without deleting unrelated items or touching credentials. */
    suspend fun importJson(rawJson: String): BackupRestoreSummary = withContext(Dispatchers.IO) {
        val backup = json.decodeFromString<StreamRelayBackup>(rawJson)
        var booksRestored = 0
        for (b in backup.books) {
            val existing = audiobookDao.byId(b.id)
            if (existing == null) {
                audiobookDao.upsert(
                    AudiobookEntity(
                        id = b.id,
                        title = b.title,
                        author = b.author,
                        coverUrl = b.coverUrl,
                        summary = b.summary,
                        genre = b.genre,
                        shelf = b.shelf,
                        sourceChatId = b.sourceChatId,
                        taskId = b.taskId,
                        infoHash = b.infoHash,
                        tracksJson = b.tracksJson,
                        currentTrackIndex = b.currentTrackIndex,
                        positionMs = b.positionMs,
                        durationMs = b.durationMs,
                        totalSizeBytes = b.totalSizeBytes,
                        playbackSpeed = b.playbackSpeed,
                        addedAt = b.addedAt,
                        lastPlayedAt = b.lastPlayedAt,
                        finishedAt = b.finishedAt,
                        narrator = b.narrator,
                        seriesName = b.seriesName,
                        seriesIndex = b.seriesIndex,
                        releaseYear = b.releaseYear,
                        asin = b.asin,
                        chaptersJson = b.chaptersJson,
                        queueOrder = b.queueOrder
                    )
                )
                booksRestored++
            } else {
                audiobookDao.updateBookMetadata(
                    id = existing.id,
                    title = existing.title.ifBlank { b.title },
                    author = existing.author.ifBlank { b.author },
                    narrator = existing.narrator.ifBlank { b.narrator },
                    seriesName = existing.seriesName ?: b.seriesName,
                    seriesIndex = existing.seriesIndex ?: b.seriesIndex,
                    releaseYear = existing.releaseYear ?: b.releaseYear,
                    genre = existing.genre ?: b.genre,
                    summary = existing.summary ?: b.summary,
                    coverUrl = existing.coverUrl ?: b.coverUrl,
                    asin = existing.asin ?: b.asin
                )
                if (existing.chaptersJson == "[]" && b.chaptersJson != "[]") {
                    audiobookDao.updateChapters(existing.id, b.chaptersJson)
                }
                booksRestored++
            }
        }

        val existingBookIds = audiobookDao.getAll().map { it.id }.toSet()
        var bookmarksRestored = 0
        for (bm in backup.bookmarks) {
            if (bm.audiobookId !in existingBookIds) continue
            bookmarkDao.upsert(
                BookmarkEntity(bm.id, bm.audiobookId, bm.trackIndex, bm.positionMs, bm.label, bm.note, bm.createdAt)
            )
            bookmarksRestored++
        }

        for (c in backup.collections) {
            collectionDao.upsertCollection(CollectionEntity(c.id, c.name, c.description, c.createdAt, c.updatedAt))
        }
        for (cb in backup.collectionBooks) {
            if (cb.audiobookId !in existingBookIds) continue
            collectionDao.upsertCollectionBook(CollectionBookEntity(cb.collectionId, cb.audiobookId, cb.position, cb.addedAt))
        }

        val existingUrls = rssDao.getFeeds().map { it.url }.toSet()
        var feedsRestored = 0
        for (f in backup.rssFeeds) {
            if (f.url in existingUrls) continue
            rssDao.upsertFeed(
                RssFeedEntity(
                    id = f.id,
                    url = f.url,
                    title = f.title,
                    addedAt = f.addedAt,
                    feedType = f.feedType,
                    coverUrl = f.coverUrl,
                    author = f.author
                )
            )
            feedsRestored++
        }

        for (s in backup.listeningSessions) {
            val cur = listeningSessionDao.get(s.dateKey, s.audiobookId)
            val best = maxOf(cur?.secondsListened ?: 0L, s.secondsListened)
            listeningSessionDao.upsert(ListeningSessionEntity(s.dateKey, s.audiobookId, best, maxOf(cur?.updatedAt ?: 0L, s.updatedAt)))
        }

        val st = backup.settings
        appPreferences.savePlaybackSettings(
            smartRewindEnabled = st.smartRewindEnabled,
            skipSilenceEnabled = st.skipSilenceEnabled,
            volumeBoostEnabled = st.volumeBoostEnabled,
            skipBackSeconds = st.skipBackSeconds,
            skipForwardSeconds = st.skipForwardSeconds
        )
        appPreferences.saveAutoSleepSettings(
            enabled = st.autoSleepEnabled,
            startMinute = st.autoSleepStartMinute,
            endMinute = st.autoSleepEndMinute,
            durationMinutes = st.autoSleepDurationMinutes,
            rewindSeconds = st.sleepRewindSeconds
        )
        appPreferences.saveGoalsAndQueueSettings(
            autoPlayNextInSeries = st.autoPlayNextInSeries,
            yearlyBookGoal = st.yearlyBookGoal,
            dailyMinutesGoal = st.dailyMinutesGoal
        )
        appPreferences.recordBackupTimestamp(System.currentTimeMillis())

        BackupRestoreSummary(
            booksRestored = booksRestored,
            bookmarksRestored = bookmarksRestored,
            collectionsRestored = backup.collections.size,
            feedsRestored = feedsRestored
        )
    }

    companion object {
        fun encodeForTest(backup: StreamRelayBackup): String =
            Json { encodeDefaults = true }.encodeToString(backup)

        fun decodeForTest(raw: String): StreamRelayBackup =
            Json { ignoreUnknownKeys = true }.decodeFromString(raw)
    }
}
