package com.streamrelay.torrent.core.player

import com.streamrelay.torrent.core.discover.BookCoverLookup
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.pipeline.ChunkManifest
import com.streamrelay.torrent.core.pipeline.ChunkManifestCodec
import com.streamrelay.torrent.core.telegram.RemoteDocument
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SyncResult(
    val scannedMessages: Int,
    val discoveredBooks: Int,
    val updatedBooks: Int
)

/**
 * Scans a private Telegram storage channel for `sr1:` StreamRelay chunked uploads and standalone
 * audio files, grouping them into [AudiobookEntity] rows without overwriting user shelves,
 * covers, authors, or playback positions.
 */
class ChannelLibrarySync(
    private val telegramClient: TelegramClient,
    private val audiobookDao: AudiobookDao,
    private val bookCoverLookup: BookCoverLookup? = null,
    private val countryProvider: suspend () -> String = { "us" },
    private val clock: () -> Long = System::currentTimeMillis
) {
    suspend fun syncChannel(
        chatId: Long,
        maxMessages: Int = DEFAULT_MAX_MESSAGES,
        fetchMissingCovers: Boolean = true
    ): SyncResult =
        withContext(Dispatchers.IO) {
            val docs = mutableListOf<RemoteDocument>()
            var fromMessageId = 0L
            var scanned = 0

            while (scanned < maxMessages) {
                val page = telegramClient.fetchDocuments(
                    chatId = chatId,
                    fromMessageId = fromMessageId,
                    limit = PAGE_SIZE
                )
                if (page.documents.isEmpty() && page.nextFromMessageId == 0L) break
                docs += page.documents
                scanned += PAGE_SIZE
                if (page.nextFromMessageId == 0L || page.nextFromMessageId == fromMessageId) break
                fromMessageId = page.nextFromMessageId
            }

            val chunkedGroups = linkedMapOf<String, MutableList<Pair<ChunkManifest, RemoteDocument>>>()
            val standaloneAudio = mutableListOf<RemoteDocument>()

            for (doc in docs) {
                val manifest = ChunkManifestCodec.decode(doc.caption)
                if (manifest != null) {
                    if (isAudioFileName(manifest.fileName) || doc.mimeType.startsWith("audio/", ignoreCase = true)) {
                        chunkedGroups.getOrPut(manifest.taskId) { mutableListOf() } += manifest to doc
                    }
                } else if (isAudioFileName(doc.fileName) || doc.mimeType.startsWith("audio/", ignoreCase = true)) {
                    standaloneAudio += doc
                }
            }

            var discovered = 0
            var updated = 0
            val now = clock()

            for ((taskId, entries) in chunkedGroups) {
                val tracks = buildTracksFromManifests(entries)
                if (tracks.isEmpty()) continue

                val totalBytes = tracks.sumOf { it.totalSizeBytes }
                val firstManifest = entries.first().first
                val title = deriveBookTitle(
                    tracks = tracks,
                    fallback = firstManifest.fileName
                )
                val id = "task:$taskId"
                val existing = audiobookDao.byId(id) ?: audiobookDao.byTaskId(taskId)
                val tracksJson = AudioTrackCodec.encode(tracks)

                if (existing != null) {
                    audiobookDao.updateTracks(
                        id = existing.id,
                        tracksJson = tracksJson,
                        totalSizeBytes = totalBytes,
                        chatId = chatId,
                        infoHash = firstManifest.infoHash
                    )
                    updated++
                } else {
                    audiobookDao.insertIfAbsent(
                        AudiobookEntity(
                            id = id,
                            title = title,
                            shelf = AudiobookEntity.SHELF_CHANNEL,
                            sourceChatId = chatId,
                            taskId = taskId,
                            infoHash = firstManifest.infoHash,
                            tracksJson = tracksJson,
                            totalSizeBytes = totalBytes,
                            addedAt = now
                        )
                    )
                    discovered++
                }
            }

            for (doc in standaloneAudio) {
                val id = "msg:$chatId:${doc.messageId}"
                val track = AudioTrack(
                    fileIndex = 0,
                    title = cleanDisplayTitle(doc.fileName.substringBeforeLast('.')),
                    fileName = doc.fileName,
                    mimeType = doc.mimeType.ifBlank { guessMimeType(doc.fileName) },
                    totalSizeBytes = doc.sizeBytes,
                    chunks = listOf(
                        AudioChunk(
                            chunkIndex = 0,
                            remoteFileId = doc.remoteFileId,
                            messageId = doc.messageId,
                            offset = 0L,
                            sizeBytes = doc.sizeBytes
                        )
                    )
                )
                val tracksJson = AudioTrackCodec.encode(listOf(track))
                val existing = audiobookDao.byId(id)
                if (existing != null) {
                    audiobookDao.updateTracks(
                        id = existing.id,
                        tracksJson = tracksJson,
                        totalSizeBytes = doc.sizeBytes,
                        chatId = chatId,
                        infoHash = null
                    )
                    updated++
                } else {
                    audiobookDao.insertIfAbsent(
                        AudiobookEntity(
                            id = id,
                            title = track.title.ifBlank { doc.fileName },
                            shelf = AudiobookEntity.SHELF_CHANNEL,
                            sourceChatId = chatId,
                            tracksJson = tracksJson,
                            totalSizeBytes = doc.sizeBytes,
                            addedAt = now
                        )
                    )
                    discovered++
                }
            }

            if (fetchMissingCovers && bookCoverLookup != null) {
                enrichMissingCovers(maxLookups = MAX_COVER_LOOKUPS_PER_SYNC)
            }

            CrashLogger.info(
                TAG,
                "Synced chat=$chatId docs=${docs.size} discovered=$discovered updated=$updated"
            )
            SyncResult(
                scannedMessages = docs.size,
                discoveredBooks = discovered,
                updatedBooks = updated
            )
        }

    /**
     * Fetches missing poster covers (and author/summary/genre when blank) for synced channel books.
     * Safe to run after Gist sync so exact covers chosen on another device are always preferred.
     */
    suspend fun enrichMissingCovers(maxLookups: Int = MAX_COVER_LOOKUPS_PER_SYNC): Int =
        withContext(Dispatchers.IO) {
            val lookup = bookCoverLookup ?: return@withContext 0
            val candidates = audiobookDao.getAll()
                .filter { it.hasPlayableAudio && it.coverUrl.isNullOrBlank() && it.title.isNotBlank() }
                .take(maxLookups)
            if (candidates.isEmpty()) return@withContext 0

            val country = runCatching { countryProvider() }.getOrDefault("us")
            var enriched = 0
            for (book in candidates) {
                val match = runCatching {
                    lookup.lookup(rawQuery = book.title, authorHint = book.author, country = country)
                        .matches.firstOrNull()
                }.getOrNull() ?: continue
                val cover = match.coverUrl?.takeIf { it.isNotBlank() } ?: continue
                audiobookDao.enrichMetadataIfMissing(
                    id = book.id,
                    title = "",
                    author = match.author,
                    coverUrl = cover,
                    summary = match.summary,
                    genre = match.genre
                )
                enriched++
            }
            if (enriched > 0) {
                CrashLogger.info(TAG, "Enriched $enriched synced book cover(s)")
            }
            enriched
        }

    /**
     * Deletes every Telegram message belonging to [book] (all track chunks plus any leftover
     * duplicate/shifted messages sharing the same [AudiobookEntity.taskId]), then removes the
     * book from the local library. Returns the number of Telegram messages deleted.
     */
    suspend fun deleteBookFromChannel(
        book: AudiobookEntity,
        fallbackChatId: Long? = null,
        maxMessages: Int = DEFAULT_MAX_MESSAGES
    ): Int = withContext(Dispatchers.IO) {
        val chatId = book.sourceChatId ?: fallbackChatId
            ?: error("No Telegram channel associated with this book.")

        val messageIds = linkedSetOf<Long>()
        AudioTrackCodec.decode(book.tracksJson).forEach { track ->
            track.chunks.forEach { chunk ->
                if (chunk.messageId > 0L) messageIds += chunk.messageId
            }
        }

        // Also sweep channel history for any duplicate/shifted chunks from paused uploads with the same taskId.
        val taskId = book.taskId?.takeIf { it.isNotBlank() }
        if (taskId != null) {
            var fromMessageId = 0L
            var scanned = 0
            while (scanned < maxMessages) {
                val page = telegramClient.fetchDocuments(
                    chatId = chatId,
                    fromMessageId = fromMessageId,
                    limit = PAGE_SIZE
                )
                if (page.documents.isEmpty() && page.nextFromMessageId == 0L) break
                for (doc in page.documents) {
                    val manifest = ChunkManifestCodec.decode(doc.caption)
                    if (manifest != null && manifest.taskId == taskId && doc.messageId > 0L) {
                        messageIds += doc.messageId
                    }
                }
                scanned += PAGE_SIZE
                if (page.nextFromMessageId == 0L || page.nextFromMessageId == fromMessageId) break
                fromMessageId = page.nextFromMessageId
            }
        }

        val toDelete = messageIds.toList()
        if (toDelete.isEmpty()) {
            error("No uploaded Telegram messages found for this book.")
        }

        toDelete.chunked(DELETE_BATCH_SIZE).forEach { batch ->
            telegramClient.deleteMessagesOrThrow(chatId, batch)
        }
        audiobookDao.deleteById(book.id)

        CrashLogger.info(
            TAG,
            "Deleted book=${book.id} from chat=$chatId messages=${toDelete.size}"
        )
        toDelete.size
    }

    internal fun buildTracksFromManifests(
        entries: List<Pair<ChunkManifest, RemoteDocument>>
    ): List<AudioTrack> {
        val byFile = entries.groupBy { it.first.fileIndex }
        return byFile.keys.sorted().mapNotNull { fileIndex ->
            val rawEntries = byFile[fileIndex].orEmpty()
            if (rawEntries.isEmpty()) return@mapNotNull null

            val fileEntries = selectBestChunkChain(rawEntries)
            if (fileEntries.isEmpty()) return@mapNotNull null
            val first = fileEntries.first().first
            val chunks = fileEntries.map { (manifest, doc) ->
                AudioChunk(
                    chunkIndex = manifest.chunkIndex,
                    remoteFileId = doc.remoteFileId,
                    messageId = doc.messageId,
                    offset = manifest.chunkOffset,
                    sizeBytes = doc.sizeBytes.takeIf { it > 0L } ?: manifest.chunkSize
                )
            }
            val computedTotal = maxOf(
                first.fileSizeBytes,
                chunks.maxOfOrNull { it.offset + it.sizeBytes } ?: 0L
            )
            AudioTrack(
                fileIndex = fileIndex,
                title = cleanDisplayTitle(first.fileName.substringBeforeLast('.')),
                fileName = first.fileName,
                mimeType = guessMimeType(first.fileName),
                totalSizeBytes = computedTotal,
                chunks = chunks
            )
        }
    }

    /**
     * Deduplicates chunk messages uploaded across pauses/resumes. Prefers entries whose
     * remote size matches [ChunkManifest.chunkSize] and newest messageId on ties, and
     * picks a contiguous byte chain starting at offset 0 whenever multiple variants exist.
     */
    private fun selectBestChunkChain(
        entries: List<Pair<ChunkManifest, RemoteDocument>>
    ): List<Pair<ChunkManifest, RemoteDocument>> {
        // First deduplicate identical (offset, size) candidates keeping the best-matching newest message.
        val canonicalByRange = entries
            .groupBy { (m, doc) ->
                val effectiveSize = doc.sizeBytes.takeIf { it > 0L } ?: m.chunkSize
                m.chunkOffset to effectiveSize
            }
            .values
            .map { candidates ->
                candidates.sortedWith(
                    compareByDescending<Pair<ChunkManifest, RemoteDocument>> { (m, doc) ->
                        doc.sizeBytes > 0L && doc.sizeBytes == m.chunkSize
                    }.thenByDescending { (_, doc) -> doc.messageId }
                ).first()
            }

        val byOffset = canonicalByRange.groupBy { it.first.chunkOffset }
        val targetTotal = entries.maxOfOrNull { it.first.fileSizeBytes } ?: 0L

        // Try to follow a contiguous chain starting at offset 0 (handles mixed legacy/threshold resume layouts).
        val bestChain = mutableListOf<Pair<ChunkManifest, RemoteDocument>>()
        val current = mutableListOf<Pair<ChunkManifest, RemoteDocument>>()
        var visited = 0

        fun dfs(offset: Long) {
            if (visited > MAX_CHAIN_VISITS) return
            visited++
            val nextCandidates = byOffset[offset].orEmpty()
                .sortedWith(
                    compareByDescending<Pair<ChunkManifest, RemoteDocument>> { (m, doc) ->
                        doc.sizeBytes > 0L && doc.sizeBytes == m.chunkSize
                    }.thenByDescending { (_, doc) -> doc.messageId }
                )
            if (nextCandidates.isEmpty()) {
                val curEnd = current.lastOrNull()?.let { (m, doc) ->
                    m.chunkOffset + (doc.sizeBytes.takeIf { it > 0L } ?: m.chunkSize)
                } ?: 0L
                val bestEnd = bestChain.lastOrNull()?.let { (m, doc) ->
                    m.chunkOffset + (doc.sizeBytes.takeIf { it > 0L } ?: m.chunkSize)
                } ?: 0L
                if (curEnd > bestEnd || (curEnd == bestEnd && current.size > bestChain.size)) {
                    bestChain.clear()
                    bestChain.addAll(current)
                }
                return
            }
            for (cand in nextCandidates) {
                val size = cand.second.sizeBytes.takeIf { it > 0L } ?: cand.first.chunkSize
                if (size <= 0L) continue
                current += cand
                dfs(cand.first.chunkOffset + size)
                current.removeAt(current.lastIndex)
                val bestEnd = bestChain.lastOrNull()?.let { (m, doc) ->
                    m.chunkOffset + (doc.sizeBytes.takeIf { it > 0L } ?: m.chunkSize)
                } ?: 0L
                if (targetTotal > 0L && bestEnd >= targetTotal) return
            }
        }

        if (byOffset.containsKey(0L)) {
            dfs(0L)
        }
        val bestEnd = bestChain.lastOrNull()?.let { (m, doc) ->
            m.chunkOffset + (doc.sizeBytes.takeIf { it > 0L } ?: m.chunkSize)
        } ?: 0L

        if (bestChain.isNotEmpty() && (targetTotal <= 0L || bestEnd >= targetTotal)) {
            return bestChain
        }

        // Fallback: keep all best-per-chunkIndex sorted by offset so missing ranges stay diagnosable.
        return entries
            .groupBy { it.first.chunkIndex }
            .values
            .map { candidates ->
                candidates.sortedWith(
                    compareByDescending<Pair<ChunkManifest, RemoteDocument>> { (m, doc) ->
                        doc.sizeBytes > 0L && doc.sizeBytes == m.chunkSize
                    }.thenByDescending { (_, doc) -> doc.messageId }
                ).first()
            }
            .sortedWith(compareBy({ it.first.chunkOffset }, { it.first.chunkIndex }))
    }

    private fun deriveBookTitle(tracks: List<AudioTrack>, fallback: String): String {
        if (tracks.size == 1) return tracks.first().title.ifBlank { cleanDisplayTitle(fallback) }
        val names = tracks.map { it.title }
        val first = names.first()
        val prefix = names.drop(1).fold(first) { acc, item -> acc.commonPrefixWith(item) }
            .trim()
            .trimEnd('-', '_', ' ', '.', '(', '[')
            .replace(Regex("(?i)(part|chapter|ch|disc|track)\\s*\\d*$"), "")
            .trim()
        return if (prefix.length >= 4) prefix else cleanDisplayTitle(first)
    }

    companion object {
        private const val TAG = "ChannelLibrarySync"
        private const val PAGE_SIZE = 100
        private const val DELETE_BATCH_SIZE = 100
        private const val DEFAULT_MAX_MESSAGES = 500
        private const val MAX_CHAIN_VISITS = 2_000
        private const val MAX_COVER_LOOKUPS_PER_SYNC = 15

        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4b", "m4a", "aac", "ogg", "opus", "flac", "wav", "wma", "webm"
        )

        fun isAudioFileName(fileName: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return ext in AUDIO_EXTENSIONS
        }

        fun guessMimeType(fileName: String): String = when (
            fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        ) {
            "m4b", "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "aac" -> "audio/aac"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "webm" -> "audio/webm"
            else -> "audio/mpeg"
        }

        fun cleanDisplayTitle(raw: String): String =
            raw.replace('_', ' ')
                .replace('.', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
    }
}
