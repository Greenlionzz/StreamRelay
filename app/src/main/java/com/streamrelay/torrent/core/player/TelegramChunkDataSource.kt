package com.streamrelay.torrent.core.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.core.telegram.TelegramFileInfo
import java.io.IOException
import java.util.LinkedHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pure JVM byte-range reader over an ordered list of Telegram [AudioChunk]s.
 * Supports seamless crossing of chunk boundaries, 2 MB read-ahead prefetching,
 * and a small 256 KB × 8 LRU block cache for snappy seeking & container probing.
 */
class TelegramChunkByteReader(
    private val telegramClient: TelegramClient,
    private val chunks: List<AudioChunk>,
    private val declaredTotalSize: Long,
    private val readAheadBytes: Long = DEFAULT_READ_AHEAD_BYTES,
    private val waitTimeoutMs: Long = DEFAULT_WAIT_TIMEOUT_MS,
    private val blockSize: Int = DEFAULT_BLOCK_SIZE,
    private val maxCachedBlocks: Int = DEFAULT_MAX_CACHED_BLOCKS,
    private val sharedCache: SharedChunkCache? = null
) {
    private val sortedChunks: List<AudioChunk> = chunks.sortedBy { it.offset }
    private val localResolvedFileIds = mutableMapOf<String, Int>()
    private val localBlockCache = object : LinkedHashMap<Pair<Int, Long>, ByteArray>(maxCachedBlocks + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Long>, ByteArray>?): Boolean =
            size > maxCachedBlocks
    }
    private var localLastActiveFileId: Int? = null

    val totalSize: Long by lazy {
        val fromChunks = sortedChunks.maxOfOrNull { it.offset + it.sizeBytes } ?: 0L
        maxOf(declaredTotalSize, fromChunks)
    }

    suspend fun read(position: Long, length: Int): ByteArray {
        if (length <= 0 || sortedChunks.isEmpty()) return ByteArray(0)
        if (position >= totalSize && totalSize > 0L) return ByteArray(0)

        val targetLength = if (totalSize > 0L) {
            minOf(length.toLong(), totalSize - position).toInt()
        } else {
            length
        }
        if (targetLength <= 0) return ByteArray(0)

        val out = ByteArray(targetLength)
        var written = 0
        var cursor = position

        while (written < targetLength) {
            val chunk = findChunk(cursor)
                ?: throw IOException(
                    "Missing audio chunk at offset $cursor (have ${sortedChunks.size} chunks, total $totalSize bytes). Try Sync Channel or re-upload."
                )
            val localOffset = cursor - chunk.offset
            val chunkRemaining = (chunk.sizeBytes - localOffset).coerceAtLeast(0L)
            if (chunkRemaining <= 0L) break

            val toRead = minOf((targetLength - written).toLong(), chunkRemaining).toInt()
            val part = readFromChunk(chunk, localOffset, toRead)
            if (part.isEmpty()) break

            System.arraycopy(part, 0, out, written, part.size)
            written += part.size
            cursor += part.size
            if (part.size < toRead) break
        }

        return if (written == targetLength) out else out.copyOf(written)
    }

    suspend fun close() {
        // Only cancel immediately when there is no shared cache; when streaming m4b files,
        // Mp4Extractor repeatedly closes/reopens DataSource during moov probing and seeking.
        if (sharedCache == null) {
            val fileId = localLastActiveFileId
            localLastActiveFileId = null
            if (fileId != null) {
                runCatching { telegramClient.cancelFileDownload(fileId) }
            }
            localBlockCache.clear()
        }
    }

    internal fun findChunk(globalOffset: Long): AudioChunk? {
        if (globalOffset < 0L) return null
        for (chunk in sortedChunks) {
            if (globalOffset >= chunk.offset && globalOffset < chunk.offset + chunk.sizeBytes) {
                return chunk
            }
        }
        return null
    }

    private suspend fun readFromChunk(chunk: AudioChunk, localOffset: Long, length: Int): ByteArray {
        val fileId = resolveFileId(chunk.remoteFileId)
        if (length > blockSize * 4) {
            return fetchRaw(fileId, chunk.sizeBytes, localOffset, length.toLong())
        }

        val out = ByteArray(length)
        var written = 0
        var cursor = localOffset

        while (written < length) {
            val blockStart = (cursor / blockSize) * blockSize
            val offsetInBlock = (cursor - blockStart).toInt()
            val cacheKey = fileId to blockStart
            val block = getCachedBlock(cacheKey) ?: run {
                val blockToFetch = minOf(blockSize.toLong(), (chunk.sizeBytes - blockStart).coerceAtLeast(0L))
                if (blockToFetch <= 0L) return if (written == 0) ByteArray(0) else out.copyOf(written)
                val fetched = fetchRaw(fileId, chunk.sizeBytes, blockStart, blockToFetch)
                if (fetched.isNotEmpty()) {
                    putCachedBlock(cacheKey, fetched)
                }
                fetched
            }
            if (offsetInBlock >= block.size) break
            val copyLen = minOf(length - written, block.size - offsetInBlock)
            System.arraycopy(block, offsetInBlock, out, written, copyLen)
            written += copyLen
            cursor += copyLen
            if (copyLen < block.size - offsetInBlock) break
        }
        return if (written == length) out else out.copyOf(written)
    }

    private fun getCachedBlock(key: Pair<Int, Long>): ByteArray? =
        if (sharedCache != null) sharedCache.getBlock(key) else localBlockCache[key]

    private fun putCachedBlock(key: Pair<Int, Long>, data: ByteArray) {
        if (sharedCache != null) sharedCache.putBlock(key, data) else localBlockCache[key] = data
    }

    private suspend fun resolveFileId(remoteFileId: String): Int {
        val cached = if (sharedCache != null) {
            sharedCache.getFileId(remoteFileId)
        } else {
            localResolvedFileIds[remoteFileId]
        }
        if (cached != null) return cached
        val info = telegramClient.resolveFileOrThrow(remoteFileId)
        if (sharedCache != null) {
            sharedCache.putFileId(remoteFileId, info.fileId)
        } else {
            localResolvedFileIds[remoteFileId] = info.fileId
        }
        return info.fileId
    }

    private suspend fun fetchRaw(fileId: Int, chunkSize: Long, offset: Long, count: Long): ByteArray {
        val previous = if (sharedCache != null) {
            sharedCache.swapActiveFileId(fileId)
        } else {
            val prev = localLastActiveFileId
            localLastActiveFileId = fileId
            prev
        }
        if (previous != null && previous != fileId) {
            runCatching { telegramClient.cancelFileDownload(previous) }
        }

        val current = telegramClient.getFileInfo(fileId)
        val effectiveSize = current?.effectiveSize?.takeIf { it > 0L } ?: chunkSize
        val safeCount = minOf(count, (effectiveSize - offset).coerceAtLeast(0L))
        if (safeCount <= 0L) return ByteArray(0)

        val prefetchLimit = minOf(maxOf(safeCount, readAheadBytes), (effectiveSize - offset).coerceAtLeast(0L))
        if (current == null || !current.hasRange(offset, safeCount)) {
            val requested = telegramClient.requestFileRangeOrThrow(fileId, offset, prefetchLimit)
            if (requested == null || !requested.hasRange(offset, safeCount)) {
                awaitRange(fileId, offset, safeCount)
            }
        }

        return try {
            telegramClient.readFilePart(fileId, offset, safeCount)
        } catch (e: Exception) {
            if (!isStaleCacheError(e.message)) throw e
            CrashLogger.info(TAG, "Recovering stale TDLib cache for fileId=$fileId offset=$offset: ${e.message}")
            telegramClient.invalidateLocalFileCache(fileId)
            val retried = telegramClient.requestFileRangeOrThrow(fileId, offset, prefetchLimit)
            if (retried == null || !retried.hasRange(offset, safeCount)) {
                awaitRange(fileId, offset, safeCount)
            }
            telegramClient.readFilePart(fileId, offset, safeCount)
        }
    }

    private fun isStaleCacheError(message: String?): Boolean {
        val m = message?.lowercase().orEmpty()
        return m.contains("not in cache") || m.contains("can't open") || m.contains("no such file")
    }

    private suspend fun awaitRange(fileId: Int, offset: Long, needed: Long) {
        val deadline = System.currentTimeMillis() + waitTimeoutMs
        while (System.currentTimeMillis() < deadline) {
            val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(50L)
            val sliceTimeout = minOf(remaining, 1_500L)
            val updated: TelegramFileInfo? = withTimeoutOrNull(sliceTimeout) {
                telegramClient.fileUpdates(fileId).first { it.hasRange(offset, needed) }
            }
            if (updated != null) return

            val polled = telegramClient.getFileInfo(fileId)
            if (polled != null && polled.hasRange(offset, needed)) return
            delay(100L)
        }
        throw IOException("Timed out waiting for Telegram stream range offset=$offset len=$needed")
    }

    companion object {
        private const val TAG = "TelegramChunkByteReader"
        const val DEFAULT_READ_AHEAD_BYTES = 2L * 1024L * 1024L
        const val DEFAULT_WAIT_TIMEOUT_MS = 30_000L
        const val DEFAULT_BLOCK_SIZE = 256 * 1024
        const val DEFAULT_MAX_CACHED_BLOCKS = 8
    }
}

/**
 * Thread-safe cache shared across [TelegramChunkDataSource] instances so m4b `moov` probing
 * and scrubbing reuse resolved TDLib file IDs and prefetched 256 KB blocks without thrashing.
 */
class SharedChunkCache(private val maxCachedBlocks: Int = 16) {
    private val resolvedFileIds = mutableMapOf<String, Int>()
    private val blocks = object : LinkedHashMap<Pair<Int, Long>, ByteArray>(maxCachedBlocks + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Long>, ByteArray>?): Boolean =
            size > maxCachedBlocks
    }
    private var activeFileId: Int? = null

    @Synchronized
    fun getFileId(remoteFileId: String): Int? = resolvedFileIds[remoteFileId]

    @Synchronized
    fun putFileId(remoteFileId: String, fileId: Int) {
        resolvedFileIds[remoteFileId] = fileId
    }

    @Synchronized
    fun getBlock(key: Pair<Int, Long>): ByteArray? = blocks[key]

    @Synchronized
    fun putBlock(key: Pair<Int, Long>, data: ByteArray) {
        blocks[key] = data
    }

    @Synchronized
    fun swapActiveFileId(newFileId: Int): Int? {
        val prev = activeFileId
        activeFileId = newFileId
        return prev
    }

    @Synchronized
    fun takeActiveFileId(): Int? {
        val prev = activeFileId
        activeFileId = null
        return prev
    }

    @Synchronized
    fun clear() {
        resolvedFileIds.clear()
        blocks.clear()
        activeFileId = null
    }
}

/**
 * Media3 [BaseDataSource] that streams `sr://track?book=<id>&file=<idx>` URIs directly from
 * chunked or standalone Telegram documents without downloading the whole audiobook first.
 */
@UnstableApi
class TelegramChunkDataSource(
    private val telegramClient: TelegramClient,
    private val trackResolver: suspend (bookId: String, fileIndex: Int) -> AudioTrack?,
    private val sharedCache: SharedChunkCache? = null
) : BaseDataSource(true) {

    private var reader: TelegramChunkByteReader? = null
    private var uri: Uri? = null
    private var position: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        position = dataSpec.position

        val bookId = dataSpec.uri.getQueryParameter("book")
            ?: throw IOException("Missing book parameter in URI: ${dataSpec.uri}")
        val fileIndex = dataSpec.uri.getQueryParameter("file")?.toIntOrNull()
            ?: throw IOException("Missing file parameter in URI: ${dataSpec.uri}")

        val track = runBlocking { trackResolver(bookId, fileIndex) }
            ?: throw IOException("Audiobook track not found for $bookId/$fileIndex")

        if (track.chunks.isEmpty()) {
            throw IOException("No uploaded Telegram chunks found for ${track.title}. Try Sync Channel.")
        }

        val byteReader = TelegramChunkByteReader(
            telegramClient = telegramClient,
            chunks = track.chunks,
            declaredTotalSize = track.totalSizeBytes,
            sharedCache = sharedCache
        )
        reader = byteReader
        val totalSize = byteReader.totalSize
        val availableFromPos = totalSize - position
        if (availableFromPos < 0L) {
            throw IOException("Seek position $position beyond track size $totalSize")
        }
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, availableFromPos)
        } else {
            availableFromPos
        }

        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val activeReader = reader ?: return C.RESULT_END_OF_INPUT

        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val data = try {
            runBlocking { activeReader.read(position, toRead) }
        } catch (e: IOException) {
            CrashLogger.error(TAG, "Stream read failed at offset=$position len=$toRead", e)
            throw e
        } catch (e: Exception) {
            CrashLogger.error(TAG, "Stream read failed at offset=$position len=$toRead", e)
            throw IOException(e.message ?: "Telegram stream read failed", e)
        }
        if (data.isEmpty()) return C.RESULT_END_OF_INPUT

        System.arraycopy(data, 0, buffer, offset, data.size)
        position += data.size
        bytesRemaining -= data.size
        bytesTransferred(data.size)
        return data.size
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        if (opened) {
            opened = false
            val activeReader = reader
            reader = null
            if (activeReader != null) {
                runCatching { runBlocking { activeReader.close() } }
            }
            transferEnded()
        }
        uri = null
    }

    class Factory(
        private val telegramClient: TelegramClient,
        private val trackResolver: suspend (bookId: String, fileIndex: Int) -> AudioTrack?
    ) : DataSource.Factory {
        private val sharedCache = SharedChunkCache()

        override fun createDataSource(): DataSource =
            TelegramChunkDataSource(telegramClient, trackResolver, sharedCache)

        suspend fun cancelActiveDownload() {
            val fileId = sharedCache.takeActiveFileId()
            if (fileId != null) {
                runCatching { telegramClient.cancelFileDownload(fileId) }
            }
        }

        suspend fun release() {
            cancelActiveDownload()
            sharedCache.clear()
        }
    }

    private companion object {
        const val TAG = "TelegramChunkDataSource"
    }
}
