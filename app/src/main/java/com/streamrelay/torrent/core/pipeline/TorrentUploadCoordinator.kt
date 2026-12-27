package com.streamrelay.torrent.core.pipeline

import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.telegram.RemoteDocument
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.core.telegram.TelegramLimits
import com.streamrelay.torrent.core.telegram.TelegramUploadEvent
import com.streamrelay.torrent.core.torrent.ChunkRef
import com.streamrelay.torrent.core.torrent.TorrentEngine
import com.streamrelay.torrent.core.torrent.TorrentFileInfo
import com.streamrelay.torrent.core.torrent.TorrentPipelineStatus
import com.streamrelay.torrent.core.torrent.TorrentRequest
import com.streamrelay.torrent.core.torrent.TorrentState
import com.streamrelay.torrent.data.local.TorrentTaskDao
import com.streamrelay.torrent.data.local.TorrentTaskEntity
import java.io.File
import java.io.RandomAccessFile
import java.net.URLConnection
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Live dual-progress snapshot exposed to UI and foreground notification. */
data class PipelineProgress(
    val taskId: String,
    val status: TorrentPipelineStatus,
    val name: String = "",
    val totalSizeBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val contiguousBytes: Long = 0L,
    val uploadedBytes: Long = 0L,
    val downloadSpeedBytesPerSec: Long = 0L,
    val uploadSpeedBytesPerSec: Long = 0L,
    val peers: Int = 0,
    val thresholdPercent: Int = TorrentTaskEntity.DEFAULT_THRESHOLD_PERCENT,
    val errorMessage: String? = null
) {
    val downloadPercent: Int
        get() = if (totalSizeBytes > 0L) ((downloadedBytes * 100L) / totalSizeBytes).toInt().coerceIn(0, 100) else 0

    val uploadPercent: Int
        get() = if (totalSizeBytes > 0L) ((uploadedBytes * 100L) / totalSizeBytes).toInt().coerceIn(0, 100) else 0
}

/**
 * Coordinates sequential torrent downloading with streaming fixed-size chunk uploads to Telegram.
 *
 * Key guarantees:
 * - Runs all disk I/O strictly on [Dispatchers.IO].
 * - Throttles Room progress writes to reduce flash wear & battery drain.
 * - Uses instantaneous EWMA upload speed instead of lagging cumulative average.
 * - Retries transient Telegram upload failures with exponential backoff / FLOOD_WAIT support.
 * - Checks free disk space before slicing each chunk and skips copying single-chunk files.
 * - Reclaims temporary chunks and (when enabled) downloaded torrent data on completion/cancel.
 */
class TorrentUploadCoordinator(
    private val torrentEngine: TorrentEngine,
    private val telegramClient: TelegramClient,
    private val torrentTaskDao: TorrentTaskDao,
    private val limitsProvider: suspend () -> TelegramLimits = { TelegramLimits.REGULAR },
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val progressMap = MutableStateFlow<Map<String, PipelineProgress>>(emptyMap())
    val progress: StateFlow<Map<String, PipelineProgress>> = progressMap.asStateFlow()

    suspend fun run(taskId: String): TorrentPipelineStatus = withContext(Dispatchers.IO) {
        val task = torrentTaskDao.byId(taskId)
            ?: return@withContext TorrentPipelineStatus.FAILED.also {
                updateProgress(taskId) {
                    it.copy(status = TorrentPipelineStatus.FAILED, errorMessage = "Task not found")
                }
            }

        val limits = runCatching { limitsProvider() }.getOrDefault(TelegramLimits.REGULAR)
        val chunkSize = task.chunkSizeBytes.coerceIn(1L, limits.maxFileBytes)
        val selectedIndices = parseSelectedIndices(task.selectedFileIndices)
        val completedChunks = ChunkRef.decodeSet(task.uploadedChunkIndices).toMutableSet()
        var uploadedBytes = task.uploadedBytes

        setStatus(task.id, TorrentPipelineStatus.FETCHING_METADATA, null)
        updateProgress(task.id) {
            it.copy(
                name = task.name,
                status = TorrentPipelineStatus.FETCHING_METADATA,
                totalSizeBytes = task.totalSizeBytes,
                downloadedBytes = task.downloadedBytes,
                contiguousBytes = task.contiguousBytes,
                uploadedBytes = uploadedBytes,
                thresholdPercent = task.thresholdPercent
            )
        }

        coroutineScope {
            var lastDbWriteMs = 0L
            val monitorJob = launch {
                torrentEngine.observeState(task.id).collect { state ->
                    val now = clock()
                    val shouldPersist = state.isFinished ||
                        (state.hasMetadata && now - lastDbWriteMs >= DB_PROGRESS_WRITE_INTERVAL_MS)
                    if (shouldPersist) {
                        lastDbWriteMs = now
                        torrentTaskDao.updateDownloadProgress(
                            id = task.id,
                            downloadedBytes = state.downloadedBytes,
                            contiguousBytes = state.contiguousBytes,
                            totalSizeBytes = state.totalSizeBytes,
                            updatedAt = now
                        )
                    }
                    updateProgress(task.id) { prev ->
                        prev.copy(
                            name = state.name.ifBlank { prev.name },
                            totalSizeBytes = state.totalSizeBytes,
                            downloadedBytes = state.downloadedBytes,
                            contiguousBytes = state.contiguousBytes,
                            downloadSpeedBytesPerSec = state.downloadSpeedBytesPerSec,
                            peers = state.peers
                        )
                    }
                }
            }

            try {
                torrentEngine.start(
                    TorrentRequest(
                        taskId = task.id,
                        sourceUri = task.sourceUri,
                        isTorrentFile = task.isTorrentFile,
                        saveDir = task.saveDir,
                        selectedFileIndices = selectedIndices
                    )
                )

                val metadataState = torrentEngine.observeState(task.id).first {
                    it.hasMetadata || it.isCancelled || it.isPaused || it.errorMessage != null
                }
                checkEarlyExit(task.id, metadataState)?.let { return@coroutineScope it }

                val effectiveSelection = if (selectedIndices.isEmpty()) {
                    metadataState.files.map { it.index }.toSet()
                } else {
                    selectedIndices
                }
                val selectedFiles = metadataState.files
                    .filter { it.index in effectiveSelection && it.sizeBytes > 0L }
                    .sortedBy { it.index }
                val totalSelectedBytes = selectedFiles.sumOf { it.sizeBytes }

                torrentTaskDao.updateMetadata(
                    id = task.id,
                    infoHash = metadataState.infoHash.orEmpty(),
                    name = metadataState.name.ifBlank { task.name },
                    totalSizeBytes = totalSelectedBytes,
                    selectedFileIndices = effectiveSelection.sorted().joinToString(","),
                    updatedAt = clock()
                )

                if (selectedFiles.isEmpty()) {
                    return@coroutineScope completeTask(task)
                }

                // Wait for threshold = min(thresholdPercent * fileSize, chunkSize)
                setStatus(task.id, TorrentPipelineStatus.BUFFERING, null)
                val firstFile = selectedFiles.first()
                val thresholdBytes = computeThresholdBytes(
                    fileSizeBytes = firstFile.sizeBytes,
                    thresholdPercent = task.thresholdPercent,
                    chunkSizeBytes = chunkSize
                )
                CrashLogger.info(
                    TAG,
                    "Buffering task=${task.id} file=${firstFile.name} size=${firstFile.sizeBytes}B " +
                        "threshold=${thresholdBytes}B (${task.thresholdPercent}%) chunkSize=${chunkSize}B"
                )
                val bufferedState = torrentEngine.observeState(task.id).first { state ->
                    val contiguous = state.files.firstOrNull { it.index == firstFile.index }?.contiguousBytes ?: 0L
                    contiguous >= thresholdBytes || state.isCancelled || state.isPaused || state.errorMessage != null
                }
                checkEarlyExit(task.id, bufferedState)?.let { return@coroutineScope it }
                CrashLogger.info(
                    TAG,
                    "Threshold reached task=${task.id} contiguous=${bufferedState.contiguousBytes}B -> starting uploads"
                )

                // Stream chunk-by-chunk with strict contiguous backpressure
                setStatus(task.id, TorrentPipelineStatus.STREAMING, null)
                val chunkDir = File(task.saveDir, "$CHUNK_DIR_NAME/${task.id}").apply { mkdirs() }

                for (file in selectedFiles) {
                    val fileThreshold = computeThresholdBytes(
                        fileSizeBytes = file.sizeBytes,
                        thresholdPercent = task.thresholdPercent,
                        chunkSizeBytes = chunkSize
                    )
                    val chunks = planChunks(
                        fileSizeBytes = file.sizeBytes,
                        chunkSizeBytes = chunkSize,
                        firstChunkBytes = if (file.index == firstFile.index) fileThreshold else chunkSize
                    )
                    val chunkCount = chunks.size

                    for ((chunkIndex, range) in chunks.withIndex()) {
                        val ref = ChunkRef(file.index, chunkIndex)
                        if (ref in completedChunks) continue

                        val chunkOffset = range.offset
                        val thisChunkSize = range.size
                        val requiredContiguous = chunkOffset + thisChunkSize

                        val readyState = torrentEngine.observeState(task.id).first { state ->
                            val contiguous = state.files.firstOrNull { it.index == file.index }?.contiguousBytes ?: 0L
                            contiguous >= requiredContiguous ||
                                state.isCancelled ||
                                state.isPaused ||
                                state.errorMessage != null
                        }
                        checkEarlyExit(task.id, readyState)?.let { return@coroutineScope it }

                        val sourcePath = torrentEngine.resolveFilePath(task.id, file.index)
                            ?: error("Cannot resolve local path for file ${file.index}")
                        val sourceFile = File(sourcePath)
                        val partName = sanitizeFileName(
                            if (chunkCount > 1) {
                                "${file.name}.part${(chunkIndex + 1).toString().padStart(3, '0')}"
                            } else {
                                file.name
                            }
                        )

                        // Skip slicing copy for single-chunk files whose download is already complete.
                        val isWholeFile = chunkCount == 1 && chunkOffset == 0L && thisChunkSize == file.sizeBytes
                        val chunkFile = if (isWholeFile) {
                            sourceFile
                        } else {
                            File(chunkDir, partName)
                        }

                        try {
                            if (!isWholeFile) {
                                ensureFreeSpace(chunkDir, thisChunkSize)
                                sliceChunk(sourceFile, chunkOffset, thisChunkSize, chunkFile)
                            }
                            CrashLogger.info(
                                TAG,
                                "Uploading $partName (${chunkIndex + 1}/$chunkCount, ${thisChunkSize}B @ $chunkOffset) task=${task.id}"
                            )
                            val doc = uploadChunkWithRetry(
                                task = task,
                                infoHash = metadataState.infoHash,
                                file = file,
                                chunkFile = chunkFile,
                                partName = partName,
                                chunkIndex = chunkIndex,
                                chunkCount = chunkCount,
                                chunkOffset = chunkOffset,
                                chunkSize = thisChunkSize,
                                baseUploadedBytes = uploadedBytes
                            )

                            // Authoritative server-side size check without an extra GetMessage round-trip.
                            if (doc.sizeBytes > 0L && doc.sizeBytes != chunkFile.length()) {
                                error("Uploaded size mismatch: ${doc.sizeBytes} != ${chunkFile.length()}")
                            }

                            completedChunks += ref
                            uploadedBytes = (uploadedBytes + thisChunkSize).coerceAtMost(totalSelectedBytes)
                            CrashLogger.info(
                                TAG,
                                "Uploaded $partName (${chunkIndex + 1}/$chunkCount) totalUploaded=${uploadedBytes}B task=${task.id}"
                            )
                            torrentTaskDao.updateUploadProgress(
                                id = task.id,
                                uploadedBytes = uploadedBytes,
                                uploadedChunkIndices = ChunkRef.encodeSet(completedChunks),
                                updatedAt = clock()
                            )
                            updateProgress(task.id) { it.copy(uploadedBytes = uploadedBytes) }
                        } finally {
                            if (!isWholeFile && task.deleteChunksAfterUpload) {
                                chunkFile.delete()
                            }
                        }
                    }
                }

                setStatus(task.id, TorrentPipelineStatus.FINALIZING, null)
                if (task.deleteChunksAfterUpload) {
                    chunkDir.deleteRecursively()
                    // Reclaim full torrent payload from cache once every chunk is verified on Telegram.
                    torrentEngine.cancel(task.id, deleteFiles = true)
                    File(task.saveDir).deleteRecursively()
                }
                completeTask(task)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashLogger.error(TAG, "Pipeline failed for ${task.id}", e)
                setStatus(task.id, TorrentPipelineStatus.FAILED, e.message ?: "Streaming upload failed")
                TorrentPipelineStatus.FAILED
            } finally {
                monitorJob.cancel()
            }
        }
    }

    suspend fun pause(taskId: String) {
        torrentEngine.pause(taskId)
        setStatus(taskId, TorrentPipelineStatus.PAUSED, null)
    }

    suspend fun cancel(taskId: String, deleteFiles: Boolean = true) = withContext(Dispatchers.IO) {
        val task = torrentTaskDao.byId(taskId)
        torrentEngine.cancel(taskId, deleteFiles)
        if (deleteFiles && task != null) {
            File(task.saveDir).deleteRecursively()
        }
        setStatus(taskId, TorrentPipelineStatus.CANCELLED, null)
    }

    private suspend fun checkEarlyExit(taskId: String, state: TorrentState): TorrentPipelineStatus? =
        when {
            state.isCancelled -> {
                setStatus(taskId, TorrentPipelineStatus.CANCELLED, null)
                TorrentPipelineStatus.CANCELLED
            }

            state.isPaused -> {
                setStatus(taskId, TorrentPipelineStatus.PAUSED, null)
                TorrentPipelineStatus.PAUSED
            }

            state.errorMessage != null -> {
                setStatus(taskId, TorrentPipelineStatus.FAILED, state.errorMessage)
                TorrentPipelineStatus.FAILED
            }

            else -> null
        }

    private suspend fun completeTask(task: TorrentTaskEntity): TorrentPipelineStatus {
        torrentTaskDao.markCompleted(task.id, clock())
        updateProgress(task.id) {
            it.copy(
                status = TorrentPipelineStatus.COMPLETED,
                uploadSpeedBytesPerSec = 0L,
                downloadSpeedBytesPerSec = 0L,
                errorMessage = null
            )
        }
        return TorrentPipelineStatus.COMPLETED
    }

    private suspend fun uploadChunkWithRetry(
        task: TorrentTaskEntity,
        infoHash: String?,
        file: TorrentFileInfo,
        chunkFile: File,
        partName: String,
        chunkIndex: Int,
        chunkCount: Int,
        chunkOffset: Long,
        chunkSize: Long,
        baseUploadedBytes: Long
    ): RemoteDocument {
        var attempt = 0
        var lastError: Throwable? = null
        while (attempt < MAX_UPLOAD_ATTEMPTS) {
            attempt++
            try {
                return uploadChunkOnce(
                    task = task,
                    infoHash = infoHash,
                    file = file,
                    chunkFile = chunkFile,
                    partName = partName,
                    chunkIndex = chunkIndex,
                    chunkCount = chunkCount,
                    chunkOffset = chunkOffset,
                    chunkSize = chunkSize,
                    baseUploadedBytes = baseUploadedBytes
                ) ?: throw IllegalStateException("Telegram returned no document for $partName")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (attempt >= MAX_UPLOAD_ATTEMPTS) break
                val floodWaitMs = parseFloodWaitSeconds(e.message)?.let { (it + 1L) * 1000L }
                val backoffMs = floodWaitMs ?: (INITIAL_RETRY_BACKOFF_MS * (1L shl (attempt - 1))).coerceAtMost(30_000L)
                CrashLogger.error(
                    TAG,
                    "Chunk upload attempt $attempt/$MAX_UPLOAD_ATTEMPTS failed for $partName, retrying in ${backoffMs}ms",
                    e
                )
                delay(backoffMs)
            }
        }
        throw lastError ?: IllegalStateException("Upload failed for $partName")
    }

    private suspend fun uploadChunkOnce(
        task: TorrentTaskEntity,
        infoHash: String?,
        file: TorrentFileInfo,
        chunkFile: File,
        partName: String,
        chunkIndex: Int,
        chunkCount: Int,
        chunkOffset: Long,
        chunkSize: Long,
        baseUploadedBytes: Long
    ): RemoteDocument? {
        val mimeType = URLConnection.guessContentTypeFromName(file.name) ?: "application/octet-stream"
        val manifest = ChunkManifest(
            taskId = task.id,
            fileIndex = file.index,
            fileName = file.name,
            fileSizeBytes = file.sizeBytes,
            chunkCount = chunkCount,
            chunkIndex = chunkIndex,
            chunkOffset = chunkOffset,
            chunkSize = chunkSize,
            infoHash = infoHash
        )
        val caption = ChunkManifestCodec.encode(manifest)

        var lastSampleTime = clock()
        var lastSampleBytes = 0L
        var smoothedSpeed = 0L
        var completed: RemoteDocument? = null

        telegramClient.uploadDocument(
            chatId = task.targetChatId,
            localPath = chunkFile.absolutePath,
            fileName = partName,
            mimeType = mimeType,
            caption = caption
        ).collect { event ->
            when (event) {
                is TelegramUploadEvent.Started -> Unit
                is TelegramUploadEvent.Progress -> {
                    val now = clock()
                    val dtMs = now - lastSampleTime
                    val db = event.transferredBytes - lastSampleBytes
                    if (dtMs >= SPEED_SAMPLE_MIN_MS && db >= 0L) {
                        val instantSpeed = (db * 1000L) / dtMs
                        smoothedSpeed = if (smoothedSpeed == 0L) {
                            instantSpeed
                        } else {
                            ((smoothedSpeed * 7L) + (instantSpeed * 3L)) / 10L
                        }
                        lastSampleTime = now
                        lastSampleBytes = event.transferredBytes
                    }
                    updateProgress(task.id) {
                        it.copy(
                            uploadedBytes = baseUploadedBytes + event.transferredBytes,
                            uploadSpeedBytesPerSec = smoothedSpeed
                        )
                    }
                }

                is TelegramUploadEvent.Completed -> completed = event.document
            }
        }
        return completed
    }

    private fun ensureFreeSpace(dir: File, requiredBytes: Long) {
        val usable = dir.usableSpace
        val needed = requiredBytes + MIN_FREE_SPACE_BUFFER_BYTES
        if (usable in 1 until needed) {
            error("Low storage: ${usable / (1024 * 1024)} MB free, need ${needed / (1024 * 1024)} MB for next chunk")
        }
    }

    private fun sliceChunk(source: File, offset: Long, length: Long, target: File) {
        target.parentFile?.mkdirs()
        RandomAccessFile(source, "r").use { input ->
            input.seek(offset)
            target.outputStream().buffered(COPY_BUFFER_BYTES).use { output ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                var remaining = length
                while (remaining > 0L) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read == -1) error("Unexpected EOF while slicing ${source.name} at $offset")
                    output.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }
    }

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1F]"), "_").ifBlank { "chunk.bin" }

    private fun parseFloodWaitSeconds(message: String?): Long? =
        message?.let { Regex("FLOOD_WAIT_(\\d+)|retry after (\\d+)", RegexOption.IGNORE_CASE).find(it) }
            ?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toLongOrNull() }

    private suspend fun setStatus(taskId: String, status: TorrentPipelineStatus, error: String?) {
        torrentTaskDao.updateStatus(taskId, status.name, error, clock())
        updateProgress(taskId) { it.copy(status = status, errorMessage = error) }
    }

    private fun updateProgress(
        taskId: String,
        transform: (PipelineProgress) -> PipelineProgress
    ) {
        progressMap.update { current ->
            val prev = current[taskId] ?: PipelineProgress(
                taskId = taskId,
                status = TorrentPipelineStatus.FETCHING_METADATA
            )
            current + (taskId to transform(prev))
        }
    }

    private fun parseSelectedIndices(raw: String): Set<Int> =
        if (raw.isBlank()) {
            emptySet()
        } else {
            raw.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
        }

    companion object {
        private const val TAG = "TorrentUploadCoordinator"
        private const val CHUNK_DIR_NAME = ".sr-chunks"
        private const val COPY_BUFFER_BYTES = 512 * 1024
        private const val DB_PROGRESS_WRITE_INTERVAL_MS = 2_000L
        private const val SPEED_SAMPLE_MIN_MS = 400L
        private const val MAX_UPLOAD_ATTEMPTS = 4
        private const val INITIAL_RETRY_BACKOFF_MS = 2_000L
        private const val MIN_FREE_SPACE_BUFFER_BYTES = 32L * 1024L * 1024L

        data class ChunkRange(val offset: Long, val size: Long)

        fun planChunks(
            fileSizeBytes: Long,
            chunkSizeBytes: Long,
            firstChunkBytes: Long = chunkSizeBytes
        ): List<ChunkRange> {
            if (fileSizeBytes <= 0L || chunkSizeBytes <= 0L) return emptyList()
            val result = mutableListOf<ChunkRange>()
            var offset = 0L
            val initial = firstChunkBytes.coerceIn(1L, minOf(chunkSizeBytes, fileSizeBytes))
            result += ChunkRange(0L, initial)
            offset += initial
            while (offset < fileSizeBytes) {
                val size = minOf(chunkSizeBytes, fileSizeBytes - offset)
                result += ChunkRange(offset, size)
                offset += size
            }
            return result
        }

        fun computeThresholdBytes(
            fileSizeBytes: Long,
            thresholdPercent: Int,
            chunkSizeBytes: Long
        ): Long {
            if (fileSizeBytes <= 0L) return 0L
            val pct = thresholdPercent.coerceIn(1, 100)
            val byPercent = (fileSizeBytes * pct.toLong()) / 100L
            return minOf(byPercent, chunkSizeBytes).coerceAtLeast(1L).coerceAtMost(fileSizeBytes)
        }
    }
}
