package com.streamrelay.torrent.core.torrent

import com.streamrelay.torrent.core.pipeline.ChunkManifest
import com.streamrelay.torrent.core.pipeline.ChunkManifestCodec
import com.streamrelay.torrent.core.pipeline.TorrentUploadCoordinator
import com.streamrelay.torrent.core.telegram.RemoteDocument
import com.streamrelay.torrent.core.telegram.StorageChannel
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.core.telegram.TelegramCredentials
import com.streamrelay.torrent.core.telegram.TelegramLimits
import com.streamrelay.torrent.core.telegram.TelegramUploadEvent
import com.streamrelay.torrent.core.torrent.ContiguousByteTracker.TorrentFileRange
import com.streamrelay.torrent.data.local.TorrentTaskDao
import com.streamrelay.torrent.data.local.TorrentTaskEntity
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamRelayCoreTest {

    @Test
    fun `contiguous tracker stops at gap and handles multi-file boundaries`() {
        val tracker = ContiguousByteTracker(
            pieceLength = 100L,
            totalTorrentSize = 320L,
            files = listOf(
                TorrentFileRange(0, 0L, 150L),
                TorrentFileRange(1, 150L, 100L),
                TorrentFileRange(2, 250L, 70L)
            )
        )
        val have = setOf(0, 2)
        val contiguous = tracker.computeContiguousPerFile { it in have }
        val downloaded = tracker.computeDownloadedPerFile { it in have }

        assertEquals(100L, contiguous[0])
        assertEquals(0L, contiguous[1])
        assertEquals(50L, contiguous[2])
        assertEquals(50L, downloaded[1])
        assertEquals(50L, downloaded[2])
    }

    @Test
    fun `threshold computes min of percent and chunk size`() {
        assertEquals(50L, TorrentUploadCoordinator.computeThresholdBytes(1000L, 5, 200L))
        assertEquals(60L, TorrentUploadCoordinator.computeThresholdBytes(2000L, 5, 60L))
        assertEquals(1L, TorrentUploadCoordinator.computeThresholdBytes(10L, 5, 100L))
    }

    @Test
    fun `chunk manifest round trips cleanly`() {
        val manifest = ChunkManifest(
            taskId = "abc",
            fileIndex = 1,
            fileName = "video.mkv",
            fileSizeBytes = 1_000_000L,
            chunkCount = 4,
            chunkIndex = 2,
            chunkOffset = 500_000L,
            chunkSize = 250_000L,
            infoHash = "deadbeef"
        )
        val encoded = ChunkManifestCodec.encode(manifest)
        assertEquals(manifest, ChunkManifestCodec.decode(encoded))
    }

    @Test
    fun `chunk ref encodes and decodes sets stably`() {
        val refs = setOf(ChunkRef(1, 0), ChunkRef(0, 2), ChunkRef(0, 0))
        assertEquals("0:0,0:2,1:0", ChunkRef.encodeSet(refs))
        assertEquals(refs, ChunkRef.decodeSet("0:0,0:2,1:0"))
    }

    @Test
    fun `planChunks starts with threshold size when smaller than chunk size`() {
        val chunks = TorrentUploadCoordinator.planChunks(
            fileSizeBytes = 120L,
            chunkSizeBytes = 50L,
            firstChunkBytes = 25L
        )
        assertEquals(
            listOf(
                TorrentUploadCoordinator.Companion.ChunkRange(0L, 25L),
                TorrentUploadCoordinator.Companion.ChunkRange(25L, 50L),
                TorrentUploadCoordinator.Companion.ChunkRange(75L, 45L)
            ),
            chunks
        )
    }

    @Test
    fun `sharedBoundaryBytesInNextFile detects shared pieces accurately`() {
        val f0 = TorrentFileInfo(0, "a.bin", "a.bin", sizeBytes = 150L, torrentOffset = 0L)
        val f1 = TorrentFileInfo(1, "b.bin", "b.bin", sizeBytes = 100L, torrentOffset = 150L)
        val f2 = TorrentFileInfo(2, "c.bin", "c.bin", sizeBytes = 100L, torrentOffset = 200L)

        // Piece size 100: f0 ends at 150 (piece 1 = [100, 200)), f1 starts at 150 -> 50 shared bytes
        assertEquals(50L, TorrentUploadCoordinator.sharedBoundaryBytesInNextFile(f0, f1, 100L))
        // Piece size 100: f0 ends at 150 (piece 1), f2 starts at 200 (piece 2) -> 0 shared bytes
        assertEquals(0L, TorrentUploadCoordinator.sharedBoundaryBytesInNextFile(f0, f2, 100L))
        // Piece size 50: f0 ends cleanly on piece boundary -> 0 shared bytes
        assertEquals(0L, TorrentUploadCoordinator.sharedBoundaryBytesInNextFile(f0, f1, 50L))
    }

    @Test
    fun `isLegacyFixedChunkLayout requires chunk 0 to be completed`() {
        // Chunk 1 (50MB) finished before chunk 0 (20MB threshold) during concurrent upload -> must NOT flip layout!
        assertEquals(
            false,
            TorrentUploadCoordinator.isLegacyFixedChunkLayout(
                firstFileIndex = 0,
                completedChunks = setOf(ChunkRef(0, 1)),
                uploadedBytesCommitted = 50L,
                chunkSizeBytes = 50L,
                thresholdBytes = 20L
            )
        )
        // Legacy task where chunk 0 itself was uploaded at full 50MB -> true
        assertEquals(
            true,
            TorrentUploadCoordinator.isLegacyFixedChunkLayout(
                firstFileIndex = 0,
                completedChunks = setOf(ChunkRef(0, 0), ChunkRef(0, 1)),
                uploadedBytesCommitted = 100L,
                chunkSizeBytes = 50L,
                thresholdBytes = 20L
            )
        )
        // Modern threshold-sized chunk 0 -> false
        assertEquals(
            false,
            TorrentUploadCoordinator.isLegacyFixedChunkLayout(
                firstFileIndex = 0,
                completedChunks = setOf(ChunkRef(0, 0), ChunkRef(0, 1)),
                uploadedBytesCommitted = 70L,
                chunkSizeBytes = 50L,
                thresholdBytes = 20L
            )
        )
    }

    @Test
    fun `finished torrent with isPaused true still uploads all chunks to completion`() = runBlocking {
        val dir = createTempDirectory("sr-autopause-test").toFile()
        try {
            val file0 = File(dir, "book.m4b").apply { writeBytes(ByteArray(120) { it.toByte() }) }
            val dao = FakeTaskDao(
                TorrentTaskEntity(
                    id = "ap1",
                    sourceUri = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
                    isTorrentFile = false,
                    name = "book",
                    targetChatId = 1L,
                    saveDir = dir.absolutePath,
                    thresholdPercent = 25,
                    chunkSizeBytes = 50L,
                    deleteChunksAfterUpload = true,
                    status = TorrentPipelineStatus.FETCHING_METADATA.name,
                    createdAt = 1L,
                    updatedAt = 1L
                )
            )
            // Simulate TorrentFinishedAlert having auto-paused seeding while all bytes are already on disk.
            val state = MutableStateFlow(
                TorrentState(
                    taskId = "ap1",
                    infoHash = "0123456789abcdef0123456789abcdef01234567",
                    name = "book",
                    hasMetadata = true,
                    pieceLength = 50L,
                    files = listOf(TorrentFileInfo(0, "book.m4b", "book.m4b", 120L, 0L, 120L, 120L)),
                    selectedFileIndices = setOf(0),
                    totalSizeBytes = 120L,
                    downloadedBytes = 120L,
                    contiguousBytes = 120L,
                    isPaused = true,
                    isFinished = true
                )
            )
            val engine = object : TorrentEngine {
                override suspend fun start(request: TorrentRequest) = Unit
                override suspend fun pause(taskId: String) = Unit
                override suspend fun resume(taskId: String) = Unit
                override suspend fun cancel(taskId: String, deleteFiles: Boolean) = Unit
                override suspend fun selectFiles(taskId: String, indices: Set<Int>) = Unit
                override suspend fun focusFiles(taskId: String, activeFileIndices: Set<Int>) = Unit
                override suspend fun releaseFile(taskId: String, fileIndex: Int, deleteFile: Boolean) = Unit
                override fun observeState(taskId: String): Flow<TorrentState> = state.asStateFlow()
                override suspend fun resolveFilePath(taskId: String, fileIndex: Int): String = file0.absolutePath
            }
            val nextId = AtomicInteger(1)
            val telegram = object : TelegramClient {
                override val authState: StateFlow<TelegramAuthState> = MutableStateFlow(TelegramAuthState.Ready)
                override suspend fun start(credentials: TelegramCredentials) = Unit
                override suspend fun submitPhoneNumber(phone: String) = Unit
                override suspend fun submitCode(code: String) = Unit
                override suspend fun submitPassword(password: String) = Unit
                override suspend fun logout() = Unit
                override suspend fun getLimits(): TelegramLimits = TelegramLimits.REGULAR
                override suspend fun listPrivateChannels(): List<StorageChannel> = emptyList()
                override suspend fun createPrivateChannel(title: String): StorageChannel = StorageChannel(1L, title)
                override fun uploadDocument(
                    chatId: Long,
                    localPath: String,
                    fileName: String,
                    mimeType: String,
                    caption: String
                ): Flow<TelegramUploadEvent> = flow {
                    val size = File(localPath).length()
                    val id = nextId.getAndIncrement().toLong()
                    emit(TelegramUploadEvent.Started(id))
                    emit(TelegramUploadEvent.Completed(RemoteDocument(chatId, id, "rf$id", "uf$id", fileName, mimeType, size, caption)))
                }
                override suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument? = null
                override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) = Unit
            }

            val coordinator = TorrentUploadCoordinator(engine, telegram, dao, maxConcurrentUploads = 2)
            val status = coordinator.run("ap1")
            assertEquals(TorrentPipelineStatus.COMPLETED, status)
            assertEquals(120L, dao.byId("ap1")!!.uploadedBytes)
            assertEquals("0:0,0:1,0:2", dao.byId("ap1")!!.uploadedChunkIndices)
            assertEquals(false, dir.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `parallel chunk uploads run two concurrently and release multi-file entries safely`() = runBlocking {
        val dir = createTempDirectory("sr-parallel-test").toFile()
        try {
            val file0 = File(dir, "ep1.bin").apply { writeBytes(ByteArray(150) { it.toByte() }) }
            val file1 = File(dir, "ep2.bin").apply { writeBytes(ByteArray(150) { (it + 1).toByte() }) }

            val dao = FakeTaskDao(
                TorrentTaskEntity(
                    id = "p1",
                    sourceUri = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
                    isTorrentFile = false,
                    name = "show",
                    targetChatId = 1L,
                    saveDir = dir.absolutePath,
                    thresholdPercent = 50,
                    chunkSizeBytes = 50L,
                    deleteChunksAfterUpload = true,
                    status = TorrentPipelineStatus.FETCHING_METADATA.name,
                    createdAt = 1L,
                    updatedAt = 1L
                )
            )
            val released = mutableListOf<Pair<Int, Boolean>>()
            val focusedWindows = mutableListOf<Set<Int>>()
            val state = MutableStateFlow(
                TorrentState(
                    taskId = "p1",
                    infoHash = "0123456789abcdef0123456789abcdef01234567",
                    name = "show",
                    hasMetadata = true,
                    pieceLength = 100L,
                    files = listOf(
                        TorrentFileInfo(0, "ep1.bin", "ep1.bin", 150L, 0L, 150L, 150L),
                        TorrentFileInfo(1, "ep2.bin", "ep2.bin", 150L, 150L, 150L, 150L)
                    ),
                    selectedFileIndices = setOf(0, 1),
                    totalSizeBytes = 300L,
                    downloadedBytes = 300L,
                    contiguousBytes = 300L,
                    isFinished = true
                )
            )
            val engine = object : TorrentEngine {
                override suspend fun start(request: TorrentRequest) = Unit
                override suspend fun pause(taskId: String) = Unit
                override suspend fun resume(taskId: String) = Unit
                override suspend fun cancel(taskId: String, deleteFiles: Boolean) = Unit
                override suspend fun selectFiles(taskId: String, indices: Set<Int>) = Unit
                override suspend fun focusFiles(taskId: String, activeFileIndices: Set<Int>) {
                    focusedWindows += activeFileIndices
                }
                override suspend fun releaseFile(taskId: String, fileIndex: Int, deleteFile: Boolean) {
                    released += fileIndex to deleteFile
                }
                override fun observeState(taskId: String): Flow<TorrentState> = state.asStateFlow()
                override suspend fun resolveFilePath(taskId: String, fileIndex: Int): String =
                    if (fileIndex == 0) file0.absolutePath else file1.absolutePath
            }

            val active = AtomicInteger(0)
            val maxActive = AtomicInteger(0)
            val nextId = AtomicInteger(1)
            val telegram = object : TelegramClient {
                override val authState: StateFlow<TelegramAuthState> =
                    MutableStateFlow(TelegramAuthState.Ready)
                override suspend fun start(credentials: TelegramCredentials) = Unit
                override suspend fun submitPhoneNumber(phone: String) = Unit
                override suspend fun submitCode(code: String) = Unit
                override suspend fun submitPassword(password: String) = Unit
                override suspend fun logout() = Unit
                override suspend fun getLimits(): TelegramLimits = TelegramLimits.REGULAR
                override suspend fun listPrivateChannels(): List<StorageChannel> = emptyList()
                override suspend fun createPrivateChannel(title: String): StorageChannel =
                    StorageChannel(1L, title)
                override fun uploadDocument(
                    chatId: Long,
                    localPath: String,
                    fileName: String,
                    mimeType: String,
                    caption: String
                ): Flow<TelegramUploadEvent> = flow {
                    val cur = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, cur) }
                    try {
                        val size = File(localPath).length()
                        val id = nextId.getAndIncrement().toLong()
                        emit(TelegramUploadEvent.Started(id))
                        emit(TelegramUploadEvent.Progress(size / 2, size))
                        delay(60)
                        emit(TelegramUploadEvent.Progress(size, size))
                        emit(
                            TelegramUploadEvent.Completed(
                                RemoteDocument(chatId, id, "rf$id", "uf$id", fileName, mimeType, size, caption)
                            )
                        )
                    } finally {
                        active.decrementAndGet()
                    }
                }
                override suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument? = null
                override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) = Unit
            }

            val coordinator = TorrentUploadCoordinator(
                torrentEngine = engine,
                telegramClient = telegram,
                torrentTaskDao = dao,
                maxConcurrentUploads = 2
            )

            val result = coordinator.run("p1")
            assertEquals(TorrentPipelineStatus.COMPLETED, result)
            assertEquals(2, maxActive.get())
            assertEquals(300L, dao.byId("p1")!!.uploadedBytes)
            assertEquals("0:0,0:1,0:2,1:0,1:1,1:2", dao.byId("p1")!!.uploadedChunkIndices)
            assertTrue("Expected ep1 (index 0) to be deprioritized without mid-download deletion", (0 to false) in released)
            assertTrue("Expected rolling focus window", focusedWindows.isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `dynamic upload concurrency provider overrides default and serializes uploads at 1`() = runBlocking {
        val dir = createTempDirectory("sr-serial-test").toFile()
        try {
            val file0 = File(dir, "book.bin").apply { writeBytes(ByteArray(150) { it.toByte() }) }
            val dao = FakeTaskDao(
                TorrentTaskEntity(
                    id = "s1",
                    sourceUri = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
                    isTorrentFile = false,
                    name = "book",
                    targetChatId = 1L,
                    saveDir = dir.absolutePath,
                    thresholdPercent = 50,
                    chunkSizeBytes = 50L,
                    deleteChunksAfterUpload = true,
                    status = TorrentPipelineStatus.FETCHING_METADATA.name,
                    createdAt = 1L,
                    updatedAt = 1L
                )
            )
            val state = MutableStateFlow(
                TorrentState(
                    taskId = "s1",
                    infoHash = "0123456789abcdef0123456789abcdef01234567",
                    name = "book",
                    hasMetadata = true,
                    pieceLength = 50L,
                    files = listOf(TorrentFileInfo(0, "book.bin", "book.bin", 150L, 0L, 150L, 150L)),
                    selectedFileIndices = setOf(0),
                    totalSizeBytes = 150L,
                    downloadedBytes = 150L,
                    contiguousBytes = 150L,
                    isFinished = true
                )
            )
            val engine = object : TorrentEngine {
                override suspend fun start(request: TorrentRequest) = Unit
                override suspend fun pause(taskId: String) = Unit
                override suspend fun resume(taskId: String) = Unit
                override suspend fun cancel(taskId: String, deleteFiles: Boolean) = Unit
                override suspend fun selectFiles(taskId: String, indices: Set<Int>) = Unit
                override suspend fun focusFiles(taskId: String, activeFileIndices: Set<Int>) = Unit
                override suspend fun releaseFile(taskId: String, fileIndex: Int, deleteFile: Boolean) = Unit
                override fun observeState(taskId: String): Flow<TorrentState> = state.asStateFlow()
                override suspend fun resolveFilePath(taskId: String, fileIndex: Int): String = file0.absolutePath
            }

            val active = AtomicInteger(0)
            val maxActive = AtomicInteger(0)
            val nextId = AtomicInteger(1)
            val telegram = object : TelegramClient {
                override val authState: StateFlow<TelegramAuthState> = MutableStateFlow(TelegramAuthState.Ready)
                override suspend fun start(credentials: TelegramCredentials) = Unit
                override suspend fun submitPhoneNumber(phone: String) = Unit
                override suspend fun submitCode(code: String) = Unit
                override suspend fun submitPassword(password: String) = Unit
                override suspend fun logout() = Unit
                override suspend fun getLimits(): TelegramLimits = TelegramLimits.REGULAR
                override suspend fun listPrivateChannels(): List<StorageChannel> = emptyList()
                override suspend fun createPrivateChannel(title: String): StorageChannel = StorageChannel(1L, title)
                override fun uploadDocument(
                    chatId: Long,
                    localPath: String,
                    fileName: String,
                    mimeType: String,
                    caption: String
                ): Flow<TelegramUploadEvent> = flow {
                    val cur = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, cur) }
                    try {
                        val size = File(localPath).length()
                        val id = nextId.getAndIncrement().toLong()
                        emit(TelegramUploadEvent.Started(id))
                        delay(40)
                        emit(TelegramUploadEvent.Progress(size, size))
                        emit(TelegramUploadEvent.Completed(RemoteDocument(chatId, id, "rf$id", "uf$id", fileName, mimeType, size, caption)))
                    } finally {
                        active.decrementAndGet()
                    }
                }
                override suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument? = null
                override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) = Unit
            }

            val coordinator = TorrentUploadCoordinator(
                torrentEngine = engine,
                telegramClient = telegram,
                torrentTaskDao = dao,
                maxConcurrentUploads = 2,
                maxConcurrentUploadsProvider = { 1 }
            )

            val result = coordinator.run("s1")
            assertEquals(TorrentPipelineStatus.COMPLETED, result)
            assertEquals(1, maxActive.get())
            assertEquals(150L, dao.byId("s1")!!.uploadedBytes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `classifyTorrentError ignores released files and auto-recovers transient EOF`() {
        assertEquals(
            LibTorrentEngine.TorrentErrorAction.IGNORE_RELEASED,
            LibTorrentEngine.classifyTorrentError(
                errorMessage = "End of file",
                filename = "/cache/torrents/t1/Book/01.mp3",
                releasedFilePaths = setOf("Book/01.mp3"),
                isFinished = false,
                eofRetryCount = 0
            )
        )
        assertEquals(
            LibTorrentEngine.TorrentErrorAction.IGNORE_RELEASED,
            LibTorrentEngine.classifyTorrentError(
                errorMessage = "End of file",
                filename = "Book/02.mp3",
                releasedFilePaths = emptySet(),
                isFinished = true,
                eofRetryCount = 0
            )
        )
        assertEquals(
            LibTorrentEngine.TorrentErrorAction.RECOVER_TRANSIENT_EOF,
            LibTorrentEngine.classifyTorrentError(
                errorMessage = "End of file",
                filename = "Book/02.mp3",
                releasedFilePaths = emptySet(),
                isFinished = false,
                eofRetryCount = 0
            )
        )
        assertEquals(
            LibTorrentEngine.TorrentErrorAction.FATAL,
            LibTorrentEngine.classifyTorrentError(
                errorMessage = "End of file",
                filename = "Book/02.mp3",
                releasedFilePaths = emptySet(),
                isFinished = false,
                eofRetryCount = LibTorrentEngine.MAX_EOF_RETRIES
            )
        )
        assertEquals(
            LibTorrentEngine.TorrentErrorAction.FATAL,
            LibTorrentEngine.classifyTorrentError(
                errorMessage = "No space left on device",
                filename = "Book/02.mp3",
                releasedFilePaths = emptySet(),
                isFinished = false,
                eofRetryCount = 0
            )
        )
    }

    @Test
    fun `shouldReannounceStalled triggers on zero peers or stalled downloads with cooldown`() {
        val base = 100_000L
        // Active speed -> never re-announce
        assertEquals(
            false,
            LibTorrentEngine.shouldReannounceStalled(false, false, 0, 1024L, base + 60_000L, base, 0L)
        )
        // Paused or finished -> never re-announce
        assertEquals(
            false,
            LibTorrentEngine.shouldReannounceStalled(true, false, 0, 0L, base + 60_000L, base, 0L)
        )
        assertEquals(
            false,
            LibTorrentEngine.shouldReannounceStalled(false, true, 0, 0L, base + 60_000L, base, 0L)
        )
        // Zero peers for >= 20s -> re-announce
        assertEquals(
            true,
            LibTorrentEngine.shouldReannounceStalled(false, false, 0, 0L, base + 20_000L, base, 0L)
        )
        // Cooldown respected
        assertEquals(
            false,
            LibTorrentEngine.shouldReannounceStalled(false, false, 0, 0L, base + 25_000L, base, base + 10_000L)
        )
        // Stalled with peers for >= 45s -> re-announce
        assertEquals(
            true,
            LibTorrentEngine.shouldReannounceStalled(false, false, 5, 0L, base + 45_000L, base, 0L)
        )
    }

    @Test
    fun `libreTorrent parity tuning enables peer turnover, IPv6 DHT, and unthrottled downloads`() {
        assertEquals(0, LibTorrentEngine.TORRENT_UPLOAD_CAP_BYTES_PER_SEC)
        assertTrue(LibTorrentEngine.PEER_TURNOVER_PERCENT > 0)
        assertTrue(LibTorrentEngine.GLOBAL_CONNECTIONS_LIMIT >= 200)
        assertTrue(LibTorrentEngine.DHT_BOOTSTRAP_NODES.contains("outer.silotis.us:6881"))
        assertTrue(LibTorrentEngine.DEFAULT_PUBLIC_TRACKERS.size >= 5)
        repeat(20) {
            val port = LibTorrentEngine.pickRandomListenPort()
            assertTrue(
                "Port $port out of range",
                port in LibTorrentEngine.PORT_RANGE_FIRST until (LibTorrentEngine.PORT_RANGE_LAST - LibTorrentEngine.PORT_RETRY_RANGE)
            )
        }
    }

    private class FakeTaskDao(initial: TorrentTaskEntity) : TorrentTaskDao {
        private val map = MutableStateFlow(mapOf(initial.id to initial))
        override suspend fun upsert(task: TorrentTaskEntity) {
            map.value = map.value + (task.id to task)
        }
        override suspend fun byId(id: String): TorrentTaskEntity? = map.value[id]
        override fun observeAll(): Flow<List<TorrentTaskEntity>> = flow {
            map.collect { emit(it.values.toList()) }
        }
        override suspend fun activeTasks(): List<TorrentTaskEntity> =
            map.value.values.filter { it.status !in setOf("COMPLETED", "CANCELLED", "FAILED") }
        override suspend fun updateStatus(id: String, status: String, errorMessage: String?, updatedAt: Long) {
            map.value[id]?.let { upsert(it.copy(status = status, errorMessage = errorMessage, updatedAt = updatedAt)) }
        }
        override suspend fun updateEngineType(id: String, engineType: String, updatedAt: Long) {
            map.value[id]?.let { upsert(it.copy(engineType = engineType, status = "FETCHING_METADATA", errorMessage = null, updatedAt = updatedAt)) }
        }
        override suspend fun updateDownloadProgress(
            id: String,
            downloadedBytes: Long,
            contiguousBytes: Long,
            totalSizeBytes: Long,
            updatedAt: Long
        ) {
            map.value[id]?.let {
                upsert(it.copy(downloadedBytes = downloadedBytes, contiguousBytes = contiguousBytes, totalSizeBytes = totalSizeBytes, updatedAt = updatedAt))
            }
        }
        override suspend fun updateUploadProgress(
            id: String,
            uploadedBytes: Long,
            uploadedChunkIndices: String,
            updatedAt: Long
        ) {
            map.value[id]?.let {
                upsert(it.copy(uploadedBytes = uploadedBytes, uploadedChunkIndices = uploadedChunkIndices, updatedAt = updatedAt))
            }
        }
        override suspend fun updateMetadata(
            id: String,
            infoHash: String,
            name: String,
            totalSizeBytes: Long,
            selectedFileIndices: String,
            updatedAt: Long
        ) {
            map.value[id]?.let {
                upsert(it.copy(infoHash = infoHash, name = name, totalSizeBytes = totalSizeBytes, selectedFileIndices = selectedFileIndices, updatedAt = updatedAt))
            }
        }
        override suspend fun markCompleted(id: String, completedAt: Long) {
            map.value[id]?.let { upsert(it.copy(status = "COMPLETED", completedAt = completedAt, updatedAt = completedAt)) }
        }
        override suspend fun deleteById(id: String) {
            map.value = map.value - id
        }
    }
}
