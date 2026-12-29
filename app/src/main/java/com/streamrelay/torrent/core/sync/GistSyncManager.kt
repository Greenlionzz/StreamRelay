package com.streamrelay.torrent.core.sync

import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkDao
import com.streamrelay.torrent.data.local.BookmarkEntity
import com.streamrelay.torrent.data.local.ListeningSessionDao
import com.streamrelay.torrent.data.local.ListeningSessionEntity
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class SyncedBookProgress(
    val matchKey: String,
    val infoHash: String? = null,
    val taskId: String? = null,
    val title: String,
    val author: String = "",
    val coverUrl: String? = null,
    val summary: String? = null,
    val genre: String? = null,
    val narrator: String = "",
    val seriesName: String? = null,
    val seriesIndex: Float? = null,
    val releaseYear: Int? = null,
    val asin: String? = null,
    val chaptersJson: String = "[]",
    val queueOrder: Int? = null,
    val shelf: String,
    val currentTrackIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val updatedAt: Long = 0L
)

@Serializable
data class SyncedBookmark(
    val id: String,
    val bookKey: String,
    val trackIndex: Int,
    val positionMs: Long,
    val label: String,
    val note: String? = null,
    val createdAt: Long
)

@Serializable
data class SyncedDailyStat(
    val dateKey: String,
    val bookKey: String,
    val secondsListened: Long,
    val updatedAt: Long = 0L
)

@Serializable
data class GistSyncPayload(
    val version: Int = 2,
    val updatedAt: Long = 0L,
    val items: List<SyncedBookProgress> = emptyList(),
    val bookmarks: List<SyncedBookmark> = emptyList(),
    val dailyStats: List<SyncedDailyStat> = emptyList()
)

data class MetadataEnrichment(
    val bookId: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val summary: String?,
    val genre: String?,
    val narrator: String = "",
    val seriesName: String? = null,
    val seriesIndex: Float? = null,
    val releaseYear: Int? = null,
    val asin: String? = null,
    val chaptersJson: String? = null,
    val queueOrder: Int? = null
)

data class MergeOutcome(
    val mergedPayload: GistSyncPayload,
    val localUpdates: List<Pair<AudiobookEntity, SyncedBookProgress>>,
    val metadataUpdates: List<MetadataEnrichment> = emptyList(),
    val bookmarksToInsert: List<BookmarkEntity>,
    val sessionsToUpsert: List<ListeningSessionEntity> = emptyList(),
    val shouldPushRemote: Boolean
)

data class GistSyncResult(
    val gistId: String,
    val pulledCount: Int,
    val pushed: Boolean,
    val bookmarksPulled: Int
)

/**
 * Pure, unit-testable merge logic for cross-device Continue Listening + cover metadata sync.
 * Uses last-write-wins per book for playback state, union-fill for missing cover/author metadata,
 * and union-dedup for bookmarks.
 */
object GistSyncMerge {

    private const val TIMESTAMP_TOLERANCE_MS = 1_000L

    fun normalizeTitleAuthor(title: String, author: String): String {
        val t = title.trim().lowercase().replace(Regex("\\s+"), " ")
        val a = author.trim().lowercase().replace(Regex("\\s+"), " ")
        return "ta:$t|$a"
    }

    fun matchKeyFor(book: AudiobookEntity): String = when {
        !book.infoHash.isNullOrBlank() -> "ih:${book.infoHash.trim().lowercase()}"
        !book.taskId.isNullOrBlank() -> "tk:${book.taskId.trim()}"
        else -> normalizeTitleAuthor(book.title, book.author)
    }

    private fun bookUpdatedAt(book: AudiobookEntity): Long =
        maxOf(book.lastPlayedAt ?: 0L, book.finishedAt ?: 0L)

    fun toSynced(book: AudiobookEntity): SyncedBookProgress = SyncedBookProgress(
        matchKey = matchKeyFor(book),
        infoHash = book.infoHash?.takeIf { it.isNotBlank() }?.trim()?.lowercase(),
        taskId = book.taskId?.takeIf { it.isNotBlank() }?.trim(),
        title = book.title,
        author = book.author,
        coverUrl = book.coverUrl?.takeIf { it.isNotBlank() },
        summary = book.summary?.takeIf { it.isNotBlank() },
        genre = book.genre?.takeIf { it.isNotBlank() },
        narrator = book.narrator,
        seriesName = book.seriesName?.takeIf { it.isNotBlank() },
        seriesIndex = book.seriesIndex,
        releaseYear = book.releaseYear,
        asin = book.asin?.takeIf { it.isNotBlank() },
        chaptersJson = book.chaptersJson,
        queueOrder = book.queueOrder,
        shelf = book.shelf,
        currentTrackIndex = book.currentTrackIndex,
        positionMs = book.positionMs,
        durationMs = book.durationMs,
        playbackSpeed = book.playbackSpeed,
        updatedAt = bookUpdatedAt(book)
    )

    private fun keysFor(item: SyncedBookProgress): Set<String> = buildSet {
        add(item.matchKey)
        item.infoHash?.takeIf { it.isNotBlank() }?.let { add("ih:${it.trim().lowercase()}") }
        item.taskId?.takeIf { it.isNotBlank() }?.let { add("tk:${it.trim()}") }
        if (item.title.isNotBlank()) add(normalizeTitleAuthor(item.title, item.author))
        // Also allow matching by normalized title alone when author is missing on one side (e.g. fresh Channel sync).
        if (item.title.isNotBlank() && item.author.isBlank()) {
            add("t:${item.title.trim().lowercase().replace(Regex("\\s+"), " ")}")
        }
    }

    private fun keysFor(book: AudiobookEntity): Set<String> = buildSet {
        add(matchKeyFor(book))
        book.infoHash?.takeIf { it.isNotBlank() }?.let { add("ih:${it.trim().lowercase()}") }
        book.taskId?.takeIf { it.isNotBlank() }?.let { add("tk:${it.trim()}") }
        if (book.title.isNotBlank()) add(normalizeTitleAuthor(book.title, book.author))
    }

    private fun normalizedTitleOnly(title: String): String =
        title.trim().lowercase().replace(Regex("\\s+"), " ")

    fun merge(
        localBooks: List<AudiobookEntity>,
        localBookmarks: List<BookmarkEntity>,
        remote: GistSyncPayload?,
        nowMs: Long = System.currentTimeMillis(),
        localSessions: List<ListeningSessionEntity> = emptyList()
    ): MergeOutcome {
        val remoteItems = remote?.items.orEmpty()
        val remoteByKey = mutableMapOf<String, SyncedBookProgress>()
        val remoteByTitle = mutableMapOf<String, MutableList<SyncedBookProgress>>()
        for (item in remoteItems) {
            for (k in keysFor(item)) remoteByKey.putIfAbsent(k, item)
            if (item.title.isNotBlank()) {
                remoteByTitle.getOrPut(normalizedTitleOnly(item.title)) { mutableListOf() }.add(item)
            }
        }

        val consumedRemote = mutableSetOf<String>()
        val mergedItems = mutableListOf<SyncedBookProgress>()
        val localUpdates = mutableListOf<Pair<AudiobookEntity, SyncedBookProgress>>()
        val metadataUpdates = mutableListOf<MetadataEnrichment>()
        val localBookByKey = mutableMapOf<String, AudiobookEntity>()
        var shouldPush = remote == null

        for (book in localBooks) {
            val lKeys = keysFor(book)
            for (k in lKeys) localBookByKey.putIfAbsent(k, book)

            val localSynced = toSynced(book)
            // First try strict keys (infoHash / taskId / exact title+author), then unique title-only if local lacks author.
            val matchedRemote = lKeys.firstNotNullOfOrNull { remoteByKey[it] }
                ?: if (book.author.isBlank() && book.title.isNotBlank()) {
                    remoteByTitle[normalizedTitleOnly(book.title)]?.singleOrNull()
                } else {
                    null
                }
            if (matchedRemote != null) {
                consumedRemote.add(matchedRemote.matchKey)
                val localTs = localSynced.updatedAt
                val remoteTs = matchedRemote.updatedAt

                // Fill missing cover/author/summary/genre/series/chapters on whichever side is missing it.
                val localNeedsMeta = (book.coverUrl.isNullOrBlank() && !matchedRemote.coverUrl.isNullOrBlank()) ||
                    (book.author.isBlank() && matchedRemote.author.isNotBlank()) ||
                    (book.summary.isNullOrBlank() && !matchedRemote.summary.isNullOrBlank()) ||
                    (book.genre.isNullOrBlank() && !matchedRemote.genre.isNullOrBlank()) ||
                    (book.narrator.isBlank() && matchedRemote.narrator.isNotBlank()) ||
                    (book.seriesName.isNullOrBlank() && !matchedRemote.seriesName.isNullOrBlank()) ||
                    (book.asin.isNullOrBlank() && !matchedRemote.asin.isNullOrBlank()) ||
                    ((book.chaptersJson.isBlank() || book.chaptersJson == "[]") &&
                        matchedRemote.chaptersJson.isNotBlank() && matchedRemote.chaptersJson != "[]")
                if (localNeedsMeta) {
                    metadataUpdates.add(
                        MetadataEnrichment(
                            bookId = book.id,
                            title = if (book.title.isBlank() && matchedRemote.title.isNotBlank()) matchedRemote.title else "",
                            author = matchedRemote.author,
                            coverUrl = matchedRemote.coverUrl,
                            summary = matchedRemote.summary,
                            genre = matchedRemote.genre,
                            narrator = matchedRemote.narrator,
                            seriesName = matchedRemote.seriesName,
                            seriesIndex = matchedRemote.seriesIndex,
                            releaseYear = matchedRemote.releaseYear,
                            asin = matchedRemote.asin,
                            chaptersJson = matchedRemote.chaptersJson.takeIf { it.isNotBlank() && it != "[]" }
                        )
                    )
                }

                val remoteNeedsMeta = (matchedRemote.coverUrl.isNullOrBlank() && !localSynced.coverUrl.isNullOrBlank()) ||
                    (matchedRemote.author.isBlank() && localSynced.author.isNotBlank()) ||
                    (matchedRemote.summary.isNullOrBlank() && !localSynced.summary.isNullOrBlank()) ||
                    (matchedRemote.genre.isNullOrBlank() && !localSynced.genre.isNullOrBlank()) ||
                    (matchedRemote.narrator.isBlank() && localSynced.narrator.isNotBlank()) ||
                    (matchedRemote.seriesName.isNullOrBlank() && !localSynced.seriesName.isNullOrBlank()) ||
                    (matchedRemote.asin.isNullOrBlank() && !localSynced.asin.isNullOrBlank()) ||
                    ((matchedRemote.chaptersJson.isBlank() || matchedRemote.chaptersJson == "[]") &&
                        localSynced.chaptersJson.isNotBlank() && localSynced.chaptersJson != "[]")
                if (remoteNeedsMeta) {
                    shouldPush = true
                }

                val mergedCover = when {
                    remoteTs > localTs + TIMESTAMP_TOLERANCE_MS -> matchedRemote.coverUrl ?: localSynced.coverUrl
                    localTs > remoteTs + TIMESTAMP_TOLERANCE_MS -> localSynced.coverUrl ?: matchedRemote.coverUrl
                    else -> localSynced.coverUrl ?: matchedRemote.coverUrl
                }
                val mergedAuthor = localSynced.author.ifBlank { matchedRemote.author }
                val mergedSummary = localSynced.summary ?: matchedRemote.summary
                val mergedGenre = localSynced.genre ?: matchedRemote.genre
                val mergedNarrator = localSynced.narrator.ifBlank { matchedRemote.narrator }
                val mergedSeries = localSynced.seriesName ?: matchedRemote.seriesName
                val mergedSeriesIdx = localSynced.seriesIndex ?: matchedRemote.seriesIndex
                val mergedYear = localSynced.releaseYear ?: matchedRemote.releaseYear
                val mergedAsin = localSynced.asin ?: matchedRemote.asin
                val mergedChapters = if (localSynced.chaptersJson.isNotBlank() && localSynced.chaptersJson != "[]") {
                    localSynced.chaptersJson
                } else {
                    matchedRemote.chaptersJson
                }
                val mergedInfoHash = matchedRemote.infoHash ?: localSynced.infoHash
                val mergedTaskId = matchedRemote.taskId ?: localSynced.taskId

                when {
                    remoteTs > localTs + TIMESTAMP_TOLERANCE_MS -> {
                        localUpdates.add(book to matchedRemote)
                        mergedItems.add(
                            matchedRemote.copy(
                                matchKey = localSynced.matchKey,
                                infoHash = mergedInfoHash,
                                taskId = mergedTaskId,
                                author = mergedAuthor,
                                coverUrl = mergedCover,
                                summary = mergedSummary,
                                genre = mergedGenre,
                                narrator = mergedNarrator,
                                seriesName = mergedSeries,
                                seriesIndex = mergedSeriesIdx,
                                releaseYear = mergedYear,
                                asin = mergedAsin,
                                chaptersJson = mergedChapters
                            )
                        )
                    }
                    localTs > remoteTs + TIMESTAMP_TOLERANCE_MS -> {
                        shouldPush = true
                        mergedItems.add(
                            localSynced.copy(
                                infoHash = mergedInfoHash,
                                taskId = mergedTaskId,
                                author = mergedAuthor,
                                coverUrl = mergedCover,
                                summary = mergedSummary,
                                genre = mergedGenre,
                                narrator = mergedNarrator,
                                seriesName = mergedSeries,
                                seriesIndex = mergedSeriesIdx,
                                releaseYear = mergedYear,
                                asin = mergedAsin,
                                chaptersJson = mergedChapters
                            )
                        )
                    }
                    else -> {
                        // Roughly equal timestamps — keep whichever has further position if same track.
                        val pickRemote = matchedRemote.positionMs > localSynced.positionMs &&
                            matchedRemote.currentTrackIndex == localSynced.currentTrackIndex
                        if (pickRemote) {
                            localUpdates.add(book to matchedRemote)
                        }
                        val base = if (pickRemote) matchedRemote else localSynced
                        mergedItems.add(
                            base.copy(
                                matchKey = localSynced.matchKey,
                                infoHash = mergedInfoHash,
                                taskId = mergedTaskId,
                                author = mergedAuthor,
                                coverUrl = mergedCover,
                                summary = mergedSummary,
                                genre = mergedGenre,
                                narrator = mergedNarrator,
                                seriesName = mergedSeries,
                                seriesIndex = mergedSeriesIdx,
                                releaseYear = mergedYear,
                                asin = mergedAsin,
                                chaptersJson = mergedChapters
                            )
                        )
                    }
                }
            } else {
                // Local-only book with listening state, non-default shelf, or uploaded cover metadata.
                val hasUploadedMetadata = !localSynced.coverUrl.isNullOrBlank() &&
                    (book.hasPlayableAudio || !book.taskId.isNullOrBlank() || !book.infoHash.isNullOrBlank())
                if (localSynced.positionMs > 0L ||
                    localSynced.updatedAt > 0L ||
                    book.shelf == AudiobookEntity.SHELF_NOW_PLAYING ||
                    book.shelf == AudiobookEntity.SHELF_FINISHED ||
                    hasUploadedMetadata
                ) {
                    shouldPush = true
                    mergedItems.add(localSynced)
                }
            }
        }

        // Preserve remote-only entries so syncing from a second device never wipes them out.
        for (item in remoteItems) {
            if (item.matchKey !in consumedRemote) {
                mergedItems.add(item)
            }
        }

        // Merge bookmarks (dedup by id and by (bookKey, trackIndex, positionMs))
        val localBookmarkIds = localBookmarks.map { it.id }.toSet()
        val localBookById = localBooks.associateBy { it.id }
        val syncedLocalBookmarks = localBookmarks.mapNotNull { bm ->
            val book = localBookById[bm.audiobookId] ?: return@mapNotNull null
            SyncedBookmark(
                id = bm.id,
                bookKey = matchKeyFor(book),
                trackIndex = bm.trackIndex,
                positionMs = bm.positionMs,
                label = bm.label,
                note = bm.note,
                createdAt = bm.createdAt
            )
        }
        val remoteBookmarks = remote?.bookmarks.orEmpty()
        val mergedBookmarks = linkedMapOf<String, SyncedBookmark>()
        val dedupSignatures = mutableSetOf<String>()

        fun sig(bookKey: String, track: Int, pos: Long) = "$bookKey|$track|$pos"

        for (bm in syncedLocalBookmarks) {
            mergedBookmarks[bm.id] = bm
            dedupSignatures.add(sig(bm.bookKey, bm.trackIndex, bm.positionMs))
        }

        val bookmarksToInsert = mutableListOf<BookmarkEntity>()
        for (rbm in remoteBookmarks) {
            val s = sig(rbm.bookKey, rbm.trackIndex, rbm.positionMs)
            val alreadyMerged = rbm.id in mergedBookmarks || s in dedupSignatures
            if (!alreadyMerged) {
                mergedBookmarks[rbm.id] = rbm
                dedupSignatures.add(s)
            }
            if (rbm.id !in localBookmarkIds) {
                val targetBook = localBookByKey[rbm.bookKey]
                    ?: remoteByKey[rbm.bookKey]?.let { ri -> keysFor(ri).firstNotNullOfOrNull { localBookByKey[it] } }
                if (targetBook != null) {
                    val existsSamePos = localBookmarks.any {
                        it.audiobookId == targetBook.id &&
                            it.trackIndex == rbm.trackIndex &&
                            it.positionMs == rbm.positionMs
                    }
                    if (!existsSamePos) {
                        bookmarksToInsert.add(
                            BookmarkEntity(
                                id = rbm.id,
                                audiobookId = targetBook.id,
                                trackIndex = rbm.trackIndex,
                                positionMs = rbm.positionMs,
                                label = rbm.label,
                                note = rbm.note,
                                createdAt = rbm.createdAt
                            )
                        )
                    }
                }
            }
        }

        if (syncedLocalBookmarks.any { lb -> remoteBookmarks.none { it.id == lb.id } }) {
            shouldPush = true
        }

        // Merge daily listening stats (max seconds per (dateKey, bookKey) so multi-device listening never drops).
        val localSessionKeyMap = linkedMapOf<Pair<String, String>, SyncedDailyStat>()
        val localSessionByPair = mutableMapOf<Pair<String, String>, ListeningSessionEntity>()
        for (sess in localSessions) {
            val book = localBookById[sess.audiobookId]
            val bookKey = if (book != null) matchKeyFor(book) else sess.audiobookId
            val pair = sess.dateKey to bookKey
            localSessionByPair[pair] = sess
            val prev = localSessionKeyMap[pair]
            if (prev == null || sess.secondsListened > prev.secondsListened) {
                localSessionKeyMap[pair] = SyncedDailyStat(
                    dateKey = sess.dateKey,
                    bookKey = bookKey,
                    secondsListened = sess.secondsListened,
                    updatedAt = sess.updatedAt
                )
            }
        }
        val remoteStats = remote?.dailyStats.orEmpty()
        val sessionsToUpsert = mutableListOf<ListeningSessionEntity>()
        val mergedStats = linkedMapOf<Pair<String, String>, SyncedDailyStat>()
        mergedStats.putAll(localSessionKeyMap)
        for (rs in remoteStats) {
            val pair = rs.dateKey to rs.bookKey
            val localStat = localSessionKeyMap[pair]
            if (localStat == null || rs.secondsListened > localStat.secondsListened) {
                mergedStats[pair] = rs
                val targetBook = localBookByKey[rs.bookKey]
                    ?: remoteByKey[rs.bookKey]?.let { ri -> keysFor(ri).firstNotNullOfOrNull { localBookByKey[it] } }
                val targetAudiobookId = targetBook?.id ?: rs.bookKey
                val existingLocal = localSessionByPair[pair]
                if (existingLocal == null || rs.secondsListened > existingLocal.secondsListened) {
                    sessionsToUpsert.add(
                        ListeningSessionEntity(
                            dateKey = rs.dateKey,
                            audiobookId = targetAudiobookId,
                            secondsListened = rs.secondsListened,
                            updatedAt = maxOf(rs.updatedAt, nowMs)
                        )
                    )
                }
            }
        }
        val remoteStatMap = remoteStats.associateBy { it.dateKey to it.bookKey }
        if (localSessionKeyMap.any { (pair, ls) ->
                val rs = remoteStatMap[pair]
                rs == null || ls.secondsListened > rs.secondsListened
            }
        ) {
            shouldPush = true
        }

        val sortedItems = mergedItems.sortedByDescending { it.updatedAt }
        val sortedBookmarks = mergedBookmarks.values.sortedByDescending { it.createdAt }
        val sortedStats = mergedStats.values
            .sortedWith(compareByDescending<SyncedDailyStat> { it.dateKey }.thenByDescending { it.secondsListened })
            .take(500)
        return MergeOutcome(
            mergedPayload = GistSyncPayload(
                version = 2,
                updatedAt = nowMs,
                items = sortedItems,
                bookmarks = sortedBookmarks,
                dailyStats = sortedStats
            ),
            localUpdates = localUpdates,
            metadataUpdates = metadataUpdates,
            bookmarksToInsert = bookmarksToInsert,
            sessionsToUpsert = sessionsToUpsert,
            shouldPushRemote = shouldPush
        )
    }
}

/**
 * Syncs Continue Listening progress, uploaded book covers/metadata, bookmarks, and daily stats
 * across devices via a private GitHub Gist. Automatically discovers an existing
 * `streamrelay-progress.json` Gist when only a token is provided on a new device.
 */
class GistSyncManager(
    private val audiobookDao: AudiobookDao,
    private val bookmarkDao: BookmarkDao,
    private val appPreferences: AppPreferences,
    private val listeningSessionDao: ListeningSessionDao? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var autoSyncJob: Job? = null
    @Volatile
    private var lastAutoSyncAttemptMs = 0L

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    /** Debounced non-blocking auto-sync triggered on playback pause, shelf/bookmark edit, or startup. */
    fun scheduleAutoSync(delayMs: Long = 2_500L) {
        autoSyncJob?.cancel()
        autoSyncJob = scope.launch {
            delay(delayMs)
            val prefs = appPreferences.prefs.first()
            if (!prefs.hasGistSync || !prefs.gistAutoSync) return@launch
            lastAutoSyncAttemptMs = System.currentTimeMillis()
            runCatching { syncNow() }
        }
    }

    /** Pulls latest progress when the app returns to foreground, rate-limited to avoid API spam. */
    fun scheduleForegroundSync(minIntervalMs: Long = 20_000L) {
        val now = System.currentTimeMillis()
        if (now - lastAutoSyncAttemptMs < minIntervalMs) return
        scheduleAutoSync(delayMs = 600L)
    }

    suspend fun syncNow(): GistSyncResult = mutex.withLock {
        val prefs = appPreferences.prefs.first()
        val token = prefs.gistToken.trim()
        if (token.isEmpty()) {
            throw IllegalStateException("Add a GitHub Personal Access Token (gist scope) in Settings first.")
        }

        try {
            var existingGistId = normalizeGistId(prefs.gistId)
            if (existingGistId.isEmpty()) {
                // Auto-discover an existing StreamRelay sync Gist under this GitHub account before creating a duplicate.
                val discovered = findExistingSyncGist(token)
                if (!discovered.isNullOrBlank()) {
                    existingGistId = discovered
                    appPreferences.updateGistId(discovered)
                }
            } else if (existingGistId != prefs.gistId.trim()) {
                appPreferences.updateGistId(existingGistId)
            }

            val remotePayload: GistSyncPayload? = if (existingGistId.isNotEmpty()) {
                fetchGistPayload(token, existingGistId)
            } else {
                null
            }

            val localBooks = audiobookDao.getAll()
            val localBookmarks = bookmarkDao.getAll()
            val localSessions = listeningSessionDao?.getAll().orEmpty()
            val outcome = GistSyncMerge.merge(
                localBooks = localBooks,
                localBookmarks = localBookmarks,
                remote = remotePayload,
                localSessions = localSessions
            )

            // Apply remote progress winners locally (never overwrites local tracksJson).
            for ((book, winner) in outcome.localUpdates) {
                audiobookDao.updateProgress(
                    id = book.id,
                    trackIndex = winner.currentTrackIndex,
                    positionMs = winner.positionMs,
                    durationMs = winner.durationMs,
                    lastPlayedAt = winner.updatedAt,
                    shelf = winner.shelf
                )
                if (winner.playbackSpeed > 0f && winner.playbackSpeed != book.playbackSpeed) {
                    audiobookDao.updateSpeed(book.id, winner.playbackSpeed)
                }
            }
            // Apply missing cover/author/narrator/series/chapters metadata from remote (preserves exact tablet metadata).
            for (meta in outcome.metadataUpdates) {
                val existing = audiobookDao.byId(meta.bookId)
                if (existing != null) {
                    audiobookDao.updateBookMetadata(
                        id = existing.id,
                        title = existing.title.ifBlank { meta.title },
                        author = existing.author.ifBlank { meta.author },
                        narrator = existing.narrator.ifBlank { meta.narrator },
                        seriesName = existing.seriesName ?: meta.seriesName,
                        seriesIndex = existing.seriesIndex ?: meta.seriesIndex,
                        releaseYear = existing.releaseYear ?: meta.releaseYear,
                        genre = existing.genre ?: meta.genre,
                        summary = existing.summary ?: meta.summary,
                        coverUrl = existing.coverUrl ?: meta.coverUrl,
                        asin = existing.asin ?: meta.asin
                    )
                    if ((existing.chaptersJson.isBlank() || existing.chaptersJson == "[]") &&
                        !meta.chaptersJson.isNullOrBlank()
                    ) {
                        audiobookDao.updateChapters(existing.id, meta.chaptersJson)
                    }
                }
            }
            for (bm in outcome.bookmarksToInsert) {
                bookmarkDao.upsert(bm)
            }
            if (listeningSessionDao != null) {
                for (sess in outcome.sessionsToUpsert) {
                    listeningSessionDao.upsert(sess)
                }
            }

            val contentJson = json.encodeToString(outcome.mergedPayload)
            val finalGistId: String
            val pushed: Boolean
            if (existingGistId.isEmpty()) {
                finalGistId = createPrivateGist(token, contentJson)
                appPreferences.updateGistId(finalGistId)
                pushed = true
            } else if (outcome.shouldPushRemote) {
                updateGist(token, existingGistId, contentJson)
                finalGistId = existingGistId
                pushed = true
            } else {
                finalGistId = existingGistId
                pushed = false
            }

            val status = buildString {
                append("Synced")
                if (outcome.localUpdates.isNotEmpty()) append(" · pulled ${outcome.localUpdates.size}")
                if (outcome.metadataUpdates.isNotEmpty()) append(" · ${outcome.metadataUpdates.size} covers")
                if (outcome.bookmarksToInsert.isNotEmpty()) append(" · ${outcome.bookmarksToInsert.size} bm")
                if (pushed) append(" · pushed")
                if (
                    outcome.localUpdates.isEmpty() &&
                    outcome.metadataUpdates.isEmpty() &&
                    outcome.bookmarksToInsert.isEmpty() &&
                    !pushed
                ) {
                    append(" · up to date")
                }
            }
            appPreferences.recordGistSyncResult(System.currentTimeMillis(), status)
            GistSyncResult(
                gistId = finalGistId,
                pulledCount = outcome.localUpdates.size,
                pushed = pushed,
                bookmarksPulled = outcome.bookmarksToInsert.size
            )
        } catch (err: Exception) {
            val msg = err.message ?: "Sync failed"
            appPreferences.recordGistSyncResult(System.currentTimeMillis(), "Error: ${msg.take(80)}")
            throw err
        }
    }

    private suspend fun findExistingSyncGist(token: String): String? =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$API_BASE/gists?per_page=100")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
                .build()
            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    val arr: JsonArray = json.parseToJsonElement(body).jsonArray
                    arr.mapNotNull { it as? JsonObject }
                        .filter { obj -> obj["files"]?.jsonObject?.containsKey(GIST_FILENAME) == true }
                        .maxByOrNull { obj -> obj["updated_at"]?.jsonPrimitive?.contentOrNull.orEmpty() }
                        ?.get("id")?.jsonPrimitive?.contentOrNull
                }
            }.getOrNull()
        }

    private suspend fun fetchGistPayload(token: String, gistId: String): GistSyncPayload? =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$API_BASE/gists/$gistId")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw mapHttpError(resp.code, "fetch")
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val files = root["files"]?.jsonObject ?: return@withContext null
                val fileObj = (files[GIST_FILENAME] ?: files.values.firstOrNull())?.jsonObject
                    ?: return@withContext null
                val truncated = fileObj["truncated"]?.jsonPrimitive?.booleanOrNull == true
                val rawContent = if (truncated) {
                    val rawUrl = fileObj["raw_url"]?.jsonPrimitive?.contentOrNull
                    if (!rawUrl.isNullOrBlank()) fetchRawGistContent(token, rawUrl) else ""
                } else {
                    fileObj["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }
                if (rawContent.isBlank()) return@withContext null
                runCatching { json.decodeFromString<GistSyncPayload>(rawContent) }.getOrNull()
            }
        }

    private fun fetchRawGistContent(token: String, rawUrl: String): String {
        val req = Request.Builder()
            .url(rawUrl)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw mapHttpError(resp.code, "fetch raw")
            resp.body?.string().orEmpty()
        }
    }

    private suspend fun createPrivateGist(token: String, contentJson: String): String =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                put("description", "StreamRelay Continue Listening Sync")
                put("public", false)
                putJsonObject("files") {
                    putJsonObject(GIST_FILENAME) {
                        put("content", contentJson)
                    }
                }
            }.toString()
            val req = Request.Builder()
                .url("$API_BASE/gists")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .post(payload.toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw mapHttpError(resp.code, "create")
                val body = resp.body?.string().orEmpty()
                val root: JsonObject = json.parseToJsonElement(body).jsonObject
                root["id"]?.jsonPrimitive?.content
                    ?: throw IOException("GitHub did not return a Gist ID")
            }
        }

    private suspend fun updateGist(token: String, gistId: String, contentJson: String) =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                putJsonObject("files") {
                    putJsonObject(GIST_FILENAME) {
                        put("content", contentJson)
                    }
                }
            }.toString()
            val req = Request.Builder()
                .url("$API_BASE/gists/$gistId")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .patch(payload.toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw mapHttpError(resp.code, "update")
            }
        }

    private fun mapHttpError(code: Int, action: String): IOException = when (code) {
        401 -> IOException("Invalid GitHub token (401)")
        403 -> IOException("GitHub token lacks 'gist' scope or rate limited (403)")
        404 -> IOException("Gist not found (404) — check Gist ID or clear it to create a new one")
        else -> IOException("GitHub Gist $action failed (HTTP $code)")
    }

    companion object {
        const val GIST_FILENAME = "streamrelay-progress.json"
        private const val API_BASE = "https://api.github.com"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val GIST_ID_IN_URL = Regex("""gist\.github\.com/(?:[^/]+/)?([a-fA-F0-9]{16,40})""")

        /** Accepts either a bare Gist ID or a full `https://gist.github.com/.../<id>` URL. */
        fun normalizeGistId(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            GIST_ID_IN_URL.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            return trimmed.substringAfterLast('/').substringBefore('?').substringBefore('#')
        }
    }
}
