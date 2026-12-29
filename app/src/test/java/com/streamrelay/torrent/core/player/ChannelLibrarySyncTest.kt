package com.streamrelay.torrent.core.player

import com.streamrelay.torrent.core.pipeline.ChunkManifest
import com.streamrelay.torrent.core.pipeline.ChunkManifestCodec
import com.streamrelay.torrent.core.telegram.RemoteDocument
import com.streamrelay.torrent.core.telegram.StorageChannel
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.core.telegram.TelegramCredentials
import com.streamrelay.torrent.core.telegram.TelegramLimits
import com.streamrelay.torrent.core.telegram.TelegramMessagePage
import com.streamrelay.torrent.core.telegram.TelegramUploadEvent
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ChannelLibrarySyncTest {

    @Test
    fun `groups sr1 chunks into ordered tracks, indexes standalone audio, preserves user metadata`() = runBlocking {
        val m0 = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "t1", fileIndex = 0, fileName = "Book_Part1.m4b", fileSizeBytes = 200L, chunkCount = 2, chunkIndex = 0, chunkOffset = 0L, chunkSize = 100L, infoHash = "abc")
        )
        val m1 = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "t1", fileIndex = 0, fileName = "Book_Part1.m4b", fileSizeBytes = 200L, chunkCount = 2, chunkIndex = 1, chunkOffset = 100L, chunkSize = 100L, infoHash = "abc")
        )
        val nonAudio = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "t2", fileIndex = 0, fileName = "movie.mkv", fileSizeBytes = 500L, chunkCount = 1, chunkIndex = 0, chunkOffset = 0L, chunkSize = 500L)
        )

        val docs = listOf(
            RemoteDocument(-100L, 1L, "rf_m1", "u1", "chunk1.bin", "application/octet-stream", 100L, m1),
            RemoteDocument(-100L, 2L, "rf_m0", "u2", "chunk0.bin", "application/octet-stream", 100L, m0),
            RemoteDocument(-100L, 3L, "rf_vid", "u3", "movie.mkv", "video/x-matroska", 500L, nonAudio),
            RemoteDocument(-100L, 4L, "rf_mp3", "u4", "Short_Story.mp3", "audio/mpeg", 300L, "")
        )

        val dao = FakeAudiobookDao()
        // Pre-seed user shelf + cover + position for task t1
        dao.upsert(
            AudiobookEntity(
                id = "task:t1",
                title = "My Dune Edition",
                author = "Frank Herbert",
                coverUrl = "https://example.com/dune.jpg",
                shelf = AudiobookEntity.SHELF_NOW_PLAYING,
                taskId = "t1",
                positionMs = 45_000L,
                addedAt = 1L
            )
        )

        val sync = ChannelLibrarySync(
            telegramClient = FakeHistoryTelegramClient(docs),
            audiobookDao = dao,
            clock = { 100L }
        )

        val res = sync.syncChannel(-100L)
        assertEquals(1, res.discoveredBooks) // Short_Story.mp3
        assertEquals(1, res.updatedBooks)    // task:t1

        val book1 = dao.byId("task:t1")
        assertNotNull(book1)
        assertEquals("My Dune Edition", book1!!.title)
        assertEquals("Frank Herbert", book1.author)
        assertEquals("https://example.com/dune.jpg", book1.coverUrl)
        assertEquals(AudiobookEntity.SHELF_NOW_PLAYING, book1.shelf)
        assertEquals(45_000L, book1.positionMs)

        val tracks = AudioTrackCodec.decode(book1.tracksJson)
        assertEquals(1, tracks.size)
        assertEquals(listOf(0, 1), tracks[0].chunks.map { it.chunkIndex })

        val standalone = dao.byId("msg:-100:4")
        assertNotNull(standalone)
        assertEquals("Short Story", standalone!!.title)
        assertEquals(AudiobookEntity.SHELF_CHANNEL, standalone.shelf)
    }

    @Test
    fun `selects valid contiguous chunk chain when duplicate or shifted chunks exist after resume`() = runBlocking {
        // Threshold layout: [0, 30), [30, 80), [80, 120) = 120 bytes
        val t0 = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "m4b1", fileIndex = 0, fileName = "Book.m4b", fileSizeBytes = 120L, chunkCount = 3, chunkIndex = 0, chunkOffset = 0L, chunkSize = 30L)
        )
        val t1Old = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "m4b1", fileIndex = 0, fileName = "Book.m4b", fileSizeBytes = 120L, chunkCount = 3, chunkIndex = 1, chunkOffset = 30L, chunkSize = 50L)
        )
        val t1New = t1Old
        val t2 = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "m4b1", fileIndex = 0, fileName = "Book.m4b", fileSizeBytes = 120L, chunkCount = 3, chunkIndex = 2, chunkOffset = 80L, chunkSize = 40L)
        )
        // Stray shifted legacy chunk from a bad resume: [50, 100)
        val shifted = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "m4b1", fileIndex = 0, fileName = "Book.m4b", fileSizeBytes = 120L, chunkCount = 3, chunkIndex = 1, chunkOffset = 50L, chunkSize = 50L)
        )

        val docs = listOf(
            // Newest-first messageId=50 is the bad shifted chunk for chunkIndex=1!
            RemoteDocument(-100L, 50L, "rf_bad", "u0", "Book.m4b.part002", "application/octet-stream", 50L, shifted),
            RemoteDocument(-100L, 40L, "rf_t2", "u1", "Book.m4b.part003", "application/octet-stream", 40L, t2),
            RemoteDocument(-100L, 30L, "rf_t1_new", "u2", "Book.m4b.part002", "application/octet-stream", 50L, t1New),
            RemoteDocument(-100L, 20L, "rf_t1_old", "u3", "Book.m4b.part002", "application/octet-stream", 49L, t1Old),
            RemoteDocument(-100L, 10L, "rf_t0", "u4", "Book.m4b.part001", "application/octet-stream", 30L, t0)
        )

        val dao = FakeAudiobookDao()
        val sync = ChannelLibrarySync(FakeHistoryTelegramClient(docs), dao, clock = { 10L })
        sync.syncChannel(-100L)

        val book = dao.byId("task:m4b1")!!
        val chunks = AudioTrackCodec.decode(book.tracksJson).single().chunks
        assertEquals(listOf("rf_t0", "rf_t1_new", "rf_t2"), chunks.map { it.remoteFileId })
        assertEquals(listOf(0L, 30L, 80L), chunks.map { it.offset })
        assertEquals(listOf(30L, 50L, 40L), chunks.map { it.sizeBytes })
    }

    @Test
    fun `deleteBookFromChannel deletes all track chunks plus orphaned taskId messages and removes local book`() = runBlocking {
        val m0 = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "del1", fileIndex = 0, fileName = "Book.m4b", fileSizeBytes = 200L, chunkCount = 2, chunkIndex = 0, chunkOffset = 0L, chunkSize = 100L)
        )
        val m1 = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "del1", fileIndex = 0, fileName = "Book.m4b", fileSizeBytes = 200L, chunkCount = 2, chunkIndex = 1, chunkOffset = 100L, chunkSize = 100L)
        )
        val mOther = ChunkManifestCodec.encode(
            ChunkManifest(taskId = "other", fileIndex = 0, fileName = "Keep.m4b", fileSizeBytes = 100L, chunkCount = 1, chunkIndex = 0, chunkOffset = 0L, chunkSize = 100L)
        )
        val docs = listOf(
            RemoteDocument(-100L, 101L, "rf0", "u0", "Book.m4b.part001", "application/octet-stream", 100L, m0),
            RemoteDocument(-100L, 102L, "rf1", "u1", "Book.m4b.part002", "application/octet-stream", 100L, m1),
            // Orphaned duplicate from an earlier paused upload of the same task
            RemoteDocument(-100L, 103L, "rf1_dup", "u2", "Book.m4b.part002", "application/octet-stream", 100L, m1),
            // Unrelated book that must NOT be deleted
            RemoteDocument(-100L, 200L, "rf_keep", "u3", "Keep.m4b", "application/octet-stream", 100L, mOther)
        )

        val tracksJson = AudioTrackCodec.encode(
            listOf(
                AudioTrack(
                    fileIndex = 0,
                    title = "Book",
                    fileName = "Book.m4b",
                    mimeType = "audio/mp4",
                    totalSizeBytes = 200L,
                    chunks = listOf(
                        AudioChunk(0, "rf0", 101L, 0L, 100L),
                        AudioChunk(1, "rf1", 102L, 100L, 100L)
                    )
                )
            )
        )
        val book = AudiobookEntity(
            id = "task:del1",
            title = "Book",
            shelf = AudiobookEntity.SHELF_CHANNEL,
            sourceChatId = -100L,
            taskId = "del1",
            tracksJson = tracksJson,
            totalSizeBytes = 200L,
            addedAt = 1L
        )

        val dao = FakeAudiobookDao()
        dao.upsert(book)
        val telegram = FakeHistoryTelegramClient(docs)
        val sync = ChannelLibrarySync(telegram, dao, clock = { 50L })

        val deletedCount = sync.deleteBookFromChannel(book)
        assertEquals(3, deletedCount)
        assertEquals(setOf(101L, 102L, 103L), telegram.deletedIds.toSet())
        assertEquals(null, dao.byId("task:del1"))
    }

    private class FakeHistoryTelegramClient(private val docs: List<RemoteDocument>) : TelegramClient {
        val deletedIds = mutableListOf<Long>()
        override val authState: StateFlow<TelegramAuthState> = MutableStateFlow(TelegramAuthState.Ready)
        override suspend fun start(credentials: TelegramCredentials) = Unit
        override suspend fun submitPhoneNumber(phone: String) = Unit
        override suspend fun submitCode(code: String) = Unit
        override suspend fun submitPassword(password: String) = Unit
        override suspend fun logout() = Unit
        override suspend fun getLimits(): TelegramLimits = TelegramLimits.REGULAR
        override suspend fun listPrivateChannels(): List<StorageChannel> = emptyList()
        override suspend fun createPrivateChannel(title: String): StorageChannel = StorageChannel(1L, title)
        override fun uploadDocument(chatId: Long, localPath: String, fileName: String, mimeType: String, caption: String): Flow<TelegramUploadEvent> = emptyFlow()
        override suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument? = null
        override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) {
            deletedIds += messageIds
        }
        override suspend fun fetchDocuments(chatId: Long, fromMessageId: Long, limit: Int): TelegramMessagePage =
            if (fromMessageId == 0L) TelegramMessagePage(docs, 0L) else TelegramMessagePage(emptyList(), 0L)
    }

    private class FakeAudiobookDao : AudiobookDao {
        private val map = MutableStateFlow<Map<String, AudiobookEntity>>(emptyMap())

        override suspend fun upsert(book: AudiobookEntity) {
            map.value = map.value + (book.id to book)
        }

        override suspend fun insertIfAbsent(book: AudiobookEntity): Long {
            if (book.id in map.value) return -1L
            upsert(book)
            return 1L
        }

        override suspend fun byId(id: String): AudiobookEntity? = map.value[id]
        override suspend fun byTaskId(taskId: String): AudiobookEntity? = map.value.values.firstOrNull { it.taskId == taskId }
        override fun observeAll(): Flow<List<AudiobookEntity>> = map.map { it.values.toList() }
        override suspend fun getAll(): List<AudiobookEntity> = map.value.values.toList()
        override fun observeByShelf(shelf: String): Flow<List<AudiobookEntity>> =
            map.map { m -> m.values.filter { it.shelf == shelf } }

        override suspend fun updateShelf(id: String, shelf: String, finishedAt: Long?) {
            map.value[id]?.let { upsert(it.copy(shelf = shelf, finishedAt = finishedAt)) }
        }

        override suspend fun updateProgress(id: String, trackIndex: Int, positionMs: Long, durationMs: Long, lastPlayedAt: Long, shelf: String) {
            map.value[id]?.let {
                upsert(it.copy(currentTrackIndex = trackIndex, positionMs = positionMs, durationMs = durationMs, lastPlayedAt = lastPlayedAt, shelf = shelf))
            }
        }

        override suspend fun updateSpeed(id: String, speed: Float) {
            map.value[id]?.let { upsert(it.copy(playbackSpeed = speed)) }
        }

        override suspend fun updateTracks(id: String, tracksJson: String, totalSizeBytes: Long, chatId: Long, infoHash: String?) {
            map.value[id]?.let {
                upsert(it.copy(tracksJson = tracksJson, totalSizeBytes = totalSizeBytes, sourceChatId = chatId, infoHash = infoHash ?: it.infoHash))
            }
        }

        override suspend fun enrichMetadataIfMissing(
            id: String,
            title: String,
            author: String,
            coverUrl: String?,
            summary: String?,
            genre: String?
        ) {
            map.value[id]?.let { existing ->
                upsert(
                    existing.copy(
                        title = title.ifBlank { existing.title },
                        author = existing.author.ifBlank { author },
                        coverUrl = existing.coverUrl?.takeIf { it.isNotBlank() } ?: coverUrl,
                        summary = existing.summary?.takeIf { it.isNotBlank() } ?: summary,
                        genre = existing.genre?.takeIf { it.isNotBlank() } ?: genre
                    )
                )
            }
        }

        override suspend fun updateBookMetadata(
            id: String,
            title: String,
            author: String,
            narrator: String,
            seriesName: String?,
            seriesIndex: Float?,
            releaseYear: Int?,
            genre: String?,
            summary: String?,
            coverUrl: String?,
            asin: String?
        ) {
            map.value[id]?.let { existing ->
                upsert(
                    existing.copy(
                        title = title,
                        author = author,
                        narrator = narrator,
                        seriesName = seriesName,
                        seriesIndex = seriesIndex,
                        releaseYear = releaseYear,
                        genre = genre,
                        summary = summary,
                        coverUrl = coverUrl,
                        asin = asin
                    )
                )
            }
        }

        override suspend fun updateChapters(id: String, chaptersJson: String) {
            map.value[id]?.let { upsert(it.copy(chaptersJson = chaptersJson)) }
        }

        override suspend fun updateQueueOrder(id: String, queueOrder: Int?) {
            map.value[id]?.let { upsert(it.copy(queueOrder = queueOrder)) }
        }

        override fun observeQueuedBooks(): Flow<List<AudiobookEntity>> =
            map.map { m -> m.values.filter { it.queueOrder != null }.sortedBy { it.queueOrder } }

        override suspend fun getQueuedBooks(): List<AudiobookEntity> =
            map.value.values.filter { it.queueOrder != null }.sortedBy { it.queueOrder }

        override suspend fun clearQueue() {
            map.value = map.value.mapValues { (_, v) -> v.copy(queueOrder = null) }
        }

        override suspend fun deleteById(id: String) {
            map.value = map.value - id
        }
    }
}
