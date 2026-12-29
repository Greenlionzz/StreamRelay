package com.streamrelay.torrent.core.sync

import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkDao
import com.streamrelay.torrent.data.local.BookmarkEntity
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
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
data class GistSyncPayload(
    val version: Int = 1,
    val updatedAt: Long = 0L,
    val items: List<SyncedBookProgress> = emptyList(),
    val bookmarks: List<SyncedBookmark> = emptyList()
)

data class MergeOutcome(
    val mergedPayload: GistSyncPayload,
    val localUpdates: List<Pair<AudiobookEntity, SyncedBookProgress>>,
    val bookmarksToInsert: List<BookmarkEntity>,
    val shouldPushRemote: Boolean
)

data class GistSyncResult(
    val gistId: String,
    val pulledCount: Int,
    val pushed: Boolean,
    val bookmarksPulled: Int
)

/**
 * Pure, unit-testable merge logic for cross-device Continue Listening sync.
 * Uses last-write-wins per book and union-dedup for bookmarks.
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
    }

    private fun keysFor(book: AudiobookEntity): Set<String> = buildSet {
        add(matchKeyFor(book))
        book.infoHash?.takeIf { it.isNotBlank() }?.let { add("ih:${it.trim().lowercase()}") }
        book.taskId?.takeIf { it.isNotBlank() }?.let { add("tk:${it.trim()}") }
        if (book.title.isNotBlank()) add(normalizeTitleAuthor(book.title, book.author))
    }

    fun merge(
        localBooks: List<AudiobookEntity>,
        localBookmarks: List<BookmarkEntity>,
        remote: GistSyncPayload?,
        nowMs: Long = System.currentTimeMillis()
    ): MergeOutcome {
        val remoteItems = remote?.items.orEmpty()
        val remoteByKey = mutableMapOf<String, SyncedBookProgress>()
        for (item in remoteItems) {
            for (k in keysFor(item)) remoteByKey.putIfAbsent(k, item)
        }

        val consumedRemote = mutableSetOf<String>()
        val mergedItems = mutableListOf<SyncedBookProgress>()
        val localUpdates = mutableListOf<Pair<AudiobookEntity, SyncedBookProgress>>()
        val localBookByKey = mutableMapOf<String, AudiobookEntity>()
        var shouldPush = remote == null

        for (book in localBooks) {
            val lKeys = keysFor(book)
            for (k in lKeys) localBookByKey.putIfAbsent(k, book)

            val localSynced = toSynced(book)
            val matchedRemote = lKeys.firstNotNullOfOrNull { remoteByKey[it] }
            if (matchedRemote != null) {
                consumedRemote.add(matchedRemote.matchKey)
                val localTs = localSynced.updatedAt
                val remoteTs = matchedRemote.updatedAt
                when {
                    remoteTs > localTs + TIMESTAMP_TOLERANCE_MS -> {
                        localUpdates.add(book to matchedRemote)
                        mergedItems.add(
                            matchedRemote.copy(
                                matchKey = localSynced.matchKey,
                                infoHash = matchedRemote.infoHash ?: localSynced.infoHash,
                                taskId = matchedRemote.taskId ?: localSynced.taskId
                            )
                        )
                    }
                    localTs > remoteTs + TIMESTAMP_TOLERANCE_MS -> {
                        shouldPush = true
                        mergedItems.add(localSynced)
                    }
                    else -> {
                        // Roughly equal timestamps — keep whichever has further position if same track.
                        val pickRemote = matchedRemote.positionMs > localSynced.positionMs &&
                            matchedRemote.currentTrackIndex == localSynced.currentTrackIndex
                        mergedItems.add(if (pickRemote) matchedRemote else localSynced)
                    }
                }
            } else {
                // Local-only book with meaningful listening state or non-default shelf.
                if (localSynced.positionMs > 0L ||
                    localSynced.updatedAt > 0L ||
                    book.shelf == AudiobookEntity.SHELF_NOW_PLAYING ||
                    book.shelf == AudiobookEntity.SHELF_FINISHED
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

        val sortedItems = mergedItems.sortedByDescending { it.updatedAt }
        val sortedBookmarks = mergedBookmarks.values.sortedByDescending { it.createdAt }
        return MergeOutcome(
            mergedPayload = GistSyncPayload(
                version = 1,
                updatedAt = nowMs,
                items = sortedItems,
                bookmarks = sortedBookmarks
            ),
            localUpdates = localUpdates,
            bookmarksToInsert = bookmarksToInsert,
            shouldPushRemote = shouldPush
        )
    }
}

/**
 * Syncs Continue Listening progress and bookmarks across devices via a private GitHub Gist.
 */
class GistSyncManager(
    private val audiobookDao: AudiobookDao,
    private val bookmarkDao: BookmarkDao,
    private val appPreferences: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var autoSyncJob: Job? = null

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

    /** Debounced non-blocking auto-sync triggered on playback pause or startup. */
    fun scheduleAutoSync(delayMs: Long = 2_500L) {
        autoSyncJob?.cancel()
        autoSyncJob = scope.launch {
            delay(delayMs)
            val prefs = appPreferences.prefs.first()
            if (!prefs.hasGistSync || !prefs.gistAutoSync) return@launch
            runCatching { syncNow() }
        }
    }

    suspend fun syncNow(): GistSyncResult = mutex.withLock {
        val prefs = appPreferences.prefs.first()
        val token = prefs.gistToken.trim()
        if (token.isEmpty()) {
            throw IllegalStateException("Add a GitHub Personal Access Token (gist scope) in Settings first.")
        }

        try {
            val existingGistId = prefs.gistId.trim()
            val remotePayload: GistSyncPayload? = if (existingGistId.isNotEmpty()) {
                fetchGistPayload(token, existingGistId)
            } else {
                null
            }

            val localBooks = audiobookDao.getAll()
            val localBookmarks = bookmarkDao.getAll()
            val outcome = GistSyncMerge.merge(
                localBooks = localBooks,
                localBookmarks = localBookmarks,
                remote = remotePayload
            )

            // Apply remote progress winners locally (never overwrites local tracksJson/coverUrl).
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
            for (bm in outcome.bookmarksToInsert) {
                bookmarkDao.upsert(bm)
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
                if (outcome.bookmarksToInsert.isNotEmpty()) append(" · ${outcome.bookmarksToInsert.size} bm")
                if (pushed) append(" · pushed")
                if (outcome.localUpdates.isEmpty() && outcome.bookmarksToInsert.isEmpty() && !pushed) {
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
                val rawContent = fileObj["content"]?.jsonPrimitive?.content.orEmpty()
                if (rawContent.isBlank()) return@withContext null
                runCatching { json.decodeFromString<GistSyncPayload>(rawContent) }.getOrNull()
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
    }
}
