package com.streamrelay.torrent.core.player

import com.streamrelay.torrent.core.telegram.RemoteDocument
import com.streamrelay.torrent.core.telegram.StorageChannel
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.core.telegram.TelegramCredentials
import com.streamrelay.torrent.core.telegram.TelegramFileInfo
import com.streamrelay.torrent.core.telegram.TelegramLimits
import com.streamrelay.torrent.core.telegram.TelegramUploadEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TelegramChunkDataSourceTest {

    @Test
    fun `reads seamlessly across chunk boundaries, seeks, and uses block cache`() = runBlocking {
        val chunk0Bytes = ByteArray(100) { it.toByte() }
        val chunk1Bytes = ByteArray(100) { (100 + it).toByte() }
        val full = chunk0Bytes + chunk1Bytes

        val fakeClient = FakeStreamingTelegramClient(
            mapOf(
                "rf0" to (1 to chunk0Bytes),
                "rf1" to (2 to chunk1Bytes)
            )
        )
        val reader = TelegramChunkByteReader(
            telegramClient = fakeClient,
            chunks = listOf(
                AudioChunk(0, "rf0", 10L, 0L, 100L),
                AudioChunk(1, "rf1", 11L, 100L, 100L)
            ),
            declaredTotalSize = 200L,
            readAheadBytes = 64L,
            blockSize = 64,
            maxCachedBlocks = 4
        )

        // Cross chunk boundary [80, 120)
        val cross = reader.read(80L, 40)
        assertArrayEquals(full.copyOfRange(80, 120), cross)

        // Seek into second chunk [150, 175)
        val sought = reader.read(150L, 25)
        assertArrayEquals(full.copyOfRange(150, 175), sought)

        // Read again inside already-cached block of chunk 1 -> must not trigger extra readFilePart
        val beforeCalls = fakeClient.readCalls
        val cached = reader.read(155L, 10)
        assertArrayEquals(full.copyOfRange(155, 165), cached)
        assertEquals(beforeCalls, fakeClient.readCalls)

        // EOF handling
        val eof = reader.read(200L, 10)
        assertEquals(0, eof.size)
        reader.close()
    }

    @Test
    fun `throws descriptive IOException on missing chunk gap`() = runBlocking {
        val fakeClient = FakeStreamingTelegramClient(
            mapOf("rf0" to (1 to ByteArray(50) { 1 }), "rf2" to (3 to ByteArray(50) { 3 }))
        )
        val reader = TelegramChunkByteReader(
            telegramClient = fakeClient,
            chunks = listOf(
                AudioChunk(0, "rf0", 10L, 0L, 50L),
                // Missing [50, 100) gap!
                AudioChunk(2, "rf2", 12L, 100L, 50L)
            ),
            declaredTotalSize = 150L,
            blockSize = 32
        )

        val err = try {
            reader.read(40L, 30)
            null
        } catch (e: java.io.IOException) {
            e
        }
        assertEquals(true, err?.message?.contains("Missing audio chunk at offset 50") == true)
    }

    @Test
    fun `shared cache preserves blocks across close and reopen during m4b seeks`() = runBlocking {
        val chunkBytes = ByteArray(128) { it.toByte() }
        val fakeClient = FakeStreamingTelegramClient(mapOf("rf0" to (1 to chunkBytes)))
        val shared = SharedChunkCache(maxCachedBlocks = 8)
        val chunks = listOf(AudioChunk(0, "rf0", 10L, 0L, 128L))

        val r1 = TelegramChunkByteReader(fakeClient, chunks, 128L, blockSize = 64, sharedCache = shared)
        val first = r1.read(0L, 16)
        assertArrayEquals(chunkBytes.copyOfRange(0, 16), first)
        r1.close()

        val callsAfterClose = fakeClient.readCalls
        val cancelsAfterClose = fakeClient.cancelCalls
        val r2 = TelegramChunkByteReader(fakeClient, chunks, 128L, blockSize = 64, sharedCache = shared)
        val second = r2.read(16L, 16)
        assertArrayEquals(chunkBytes.copyOfRange(16, 32), second)
        assertEquals(callsAfterClose, fakeClient.readCalls)
        assertEquals(0, cancelsAfterClose)
        r2.close()
    }

    @Test
    fun `recovers automatically from TDLib 400 file is not in cache error`() = runBlocking {
        val chunkBytes = ByteArray(64) { (it + 5).toByte() }
        val fakeClient = FakeStreamingTelegramClient(
            files = mapOf("rf0" to (7 to chunkBytes)),
            failFirstReadWith = IllegalStateException("400: File is not in cache")
        )
        val reader = TelegramChunkByteReader(
            telegramClient = fakeClient,
            chunks = listOf(AudioChunk(0, "rf0", 10L, 0L, 64L)),
            declaredTotalSize = 64L,
            blockSize = 64
        )

        val result = reader.read(0L, 32)
        assertArrayEquals(chunkBytes.copyOfRange(0, 32), result)
        assertEquals(1, fakeClient.invalidateCalls)
        assertEquals(2, fakeClient.readCalls)
    }

    @Test
    fun `does not cache truncated reads and assembles complete block across partial reads`() = runBlocking {
        val fullBlock = ByteArray(64) { (it + 10).toByte() }
        val fakeClient = FakeStreamingTelegramClient(
            files = mapOf("rf0" to (9 to fullBlock)),
            maxBytesPerReadCall = 24
        )
        val shared = SharedChunkCache(maxCachedBlocks = 4)
        val reader = TelegramChunkByteReader(
            telegramClient = fakeClient,
            chunks = listOf(AudioChunk(0, "rf0", 10L, 0L, 64L)),
            declaredTotalSize = 64L,
            blockSize = 64,
            sharedCache = shared
        )

        val firstRead = reader.read(0L, 64)
        assertArrayEquals(fullBlock, firstRead)
        // Must have looped across partial reads (24 + 24 + 16 = 64)
        assertEquals(3, fakeClient.readCalls)
        // Complete block is now cached -> reading again makes 0 extra read calls
        val secondRead = reader.read(10L, 30)
        assertArrayEquals(fullBlock.copyOfRange(10, 40), secondRead)
        assertEquals(3, fakeClient.readCalls)
    }

    @Test
    fun `throws IOException instead of returning fake EOF after repeated empty mid-stream reads`() = runBlocking {
        val fakeClient = FakeStreamingTelegramClient(
            files = mapOf("rf0" to (3 to ByteArray(64) { 1 })),
            alwaysReturnEmpty = true
        )
        val reader = TelegramChunkByteReader(
            telegramClient = fakeClient,
            chunks = listOf(AudioChunk(0, "rf0", 10L, 0L, 64L)),
            declaredTotalSize = 64L,
            blockSize = 64,
            waitTimeoutMs = 300L
        )

        val err = try {
            reader.read(0L, 32)
            null
        } catch (e: java.io.IOException) {
            e
        }
        assertEquals(true, err != null)
        assertEquals(TelegramChunkByteReader.MAX_EMPTY_READ_RETRIES, fakeClient.readCalls)
    }

    private class FakeStreamingTelegramClient(
        private val files: Map<String, Pair<Int, ByteArray>>,
        private var failFirstReadWith: Exception? = null,
        private val maxBytesPerReadCall: Int = Int.MAX_VALUE,
        private val alwaysReturnEmpty: Boolean = false
    ) : TelegramClient {
        private val byId = files.values.associate { it.first to it.second }
        var readCalls = 0
        var cancelCalls = 0
        var invalidateCalls = 0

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
        override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) = Unit

        override suspend fun resolveFile(remoteFileId: String): TelegramFileInfo? {
            val (id, data) = files[remoteFileId] ?: return null
            return TelegramFileInfo(id, data.size.toLong(), data.size.toLong(), "", true, 0L, data.size.toLong())
        }

        override suspend fun getFileInfo(fileId: Int): TelegramFileInfo? {
            val data = byId[fileId] ?: return null
            return TelegramFileInfo(fileId, data.size.toLong(), data.size.toLong(), "", true, 0L, data.size.toLong())
        }

        override suspend fun requestFileRange(fileId: Int, offset: Long, limit: Long): TelegramFileInfo? =
            getFileInfo(fileId)

        override suspend fun readFilePart(fileId: Int, offset: Long, count: Long): ByteArray {
            readCalls++
            val err = failFirstReadWith
            if (err != null) {
                failFirstReadWith = null
                throw err
            }
            if (alwaysReturnEmpty) return ByteArray(0)
            val data = byId[fileId] ?: return ByteArray(0)
            val start = offset.toInt().coerceIn(0, data.size)
            val cappedCount = minOf(count.toInt(), maxBytesPerReadCall)
            val end = (start + cappedCount).coerceIn(start, data.size)
            return data.copyOfRange(start, end)
        }

        override suspend fun cancelFileDownload(fileId: Int) {
            cancelCalls++
        }

        override suspend fun invalidateLocalFileCache(fileId: Int) {
            invalidateCalls++
        }
    }
}
