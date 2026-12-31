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
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * Coordinates sequential torrent downloading with parallel streaming chunk uploads to Telegram.
 *
 * Key guarantees:
 * - Runs all disk I/O strictly on [Dispatchers.IO].
 * - Triggers chunk 0 immediately at `min(thresholdPercent * fileSize, chunkSize)`.
 * - Uploads up to [maxConcurrentUploads] (or [maxConcurrentUploadsProvider]) ready chunks
 *   concurrently with aggregated EWMA speed and accurate combined byte progress.
 * - Uses a rolling 2-file priority window and boundary-safe per-file deletion for multi-file
 *   torrents so disk usage stays bounded without breaking shared piece boundaries.
 * - Retries transient Telegram upload failures with exponential backoff / FLOOD_WAIT support.
 * - Throttles Room progress writes to reduce flash wear & battery drain.
 */
class TorrentUploadCoordinator(
    private val torrentEngine: TorrentEngine,
    private val telegramClient: TelegramClient,
    private val torrentTaskDao: TorrentTaskDao,
    private val limitsProvider: suspend () -> TelegramLimits = { TelegramLimits.REGULAR },
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxConcurrentUploads: Int = DEFAULT_MAX_CONCURRENT_UPLOADS,
    private val maxConcurrentUploadsProvider: (suspend () -> Int)? = null
) {
    private val progressMap = MutableStateFlow<Map<String, PipelineProgress>>(emptyMap())
    val progress: StateFlow<Map<String, PipelineProgress>> = progressMap.asStateFlow()
    // Shared across all active tasks so running two books at once respects the global limit.
    private val uploadGateMutex = Mutex()
    private var activeUploads = 0
    private val uploadWaiters = ArrayDeque<CompletableDeferred<Unit>>()
    @Volatile
    private var currentMaxUploads = maxConcurrentUploads.coerceIn(1, MAX_CONCURRENT_UPLOADS)

    private suspend fun acquireUploadSlot() {
        while (true) {
            val waiter = uploadGateMutex.withLock {
                if (activeUploads < currentMaxUploads) {
                    activeUploads++
                    return
                }
                CompletableDeferred<Unit>().also { uploadWaiters.addLast(it) }
            }
            try {
                waiter.await()
            } catch (e: CancellationException) {
                uploadGateMutex.withLock { uploadWaiters.remove(waiter) }
                throw e
            }
        }
    }

    private suspend fun releaseUploadSlot() {
        uploadGateMutex.withLock {
            if (activeUploads > 0) activeUploads--
            while (uploadWaiters.isNotEmpty()) {
                uploadWaiters.removeFirst().complete(Unit)
            }
        }
    }

    suspend fun run(taskId: String): TorrentPipelineStatus = withContext(Dispatchers.IO) {
        val task = torrentTaskDao.byId(taskId)
            ?: return@withContext TorrentPipelineStatus.FAILED.also {
                updateProgress(taskId) {
                    it.copy(status = TorrentPipelineStatus.FAILED, errorMessage = "Task not found")
                }
            }

        val limits = runCatching { limitsProvider() }.getOrDefault(TelegramLimits.REGULAR)
        currentMaxUploads = (runCatching { maxConcurrentUploadsProvider?.invoke() }.getOrNull()
            ?: maxConcurrentUploads).coerceIn(1, MAX_CONCURRENT_UPLOADS)
        val chunkSize = task.chunkSizeBytes.coerceIn(1L, limits.maxFileBytes)
        val selectedIndices = parseSelectedIndices(task.selectedFileIndices)
        val completedChunks = ChunkRef.decodeSet(task.uploadedChunkIndices).toMutableSet()
        var uploadedBytesCommitted = task.uploadedBytes

        setStatus(task.id, TorrentPipelineStatus.FETCHING_METADATA, null)
        updateProgress(task.id) {
            it.copy(
                name = task.name,
                status = TorrentPipelineStatus.FETCHING_METADATA,
                totalSizeBytes = task.totalSizeBytes,
                downloadedBytes = task.downloadedBytes,
                contiguousBytes = task.contiguousBytes,
                uploadedBytes = uploadedBytesCommitted,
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
                val selectedPaths = com.streamrelay.torrent.core.torrent.TorrentFileTree.decodePaths(task.selectedFilePaths)
                torrentEngine.start(
                    TorrentRequest(
                        taskId = task.id,
                        sourceUri = task.sourceUri,
                        isTorrentFile = task.isTorrentFile,
                        saveDir = task.saveDir,
                        selectedFileIndices = selectedIndices,
                        selectedFilePaths = selectedPaths
                    )
                )

                val metadataState = torrentEngine.observeState(task.id).first {
                    it.hasMetadata || it.isCancelled || it.isPaused || it.errorMessage != null
                }
                if (!metadataState.hasMetadata || metadataState.isCancelled) {
                    checkEarlyExit(task.id, metadataState)?.let { return@coroutineScope it }
                }

                // SeedrEngine and LocalFileEngine already provide the exact final file list indexed from 0.
                val effectiveSelection = if (
                    selectedIndices.isEmpty() ||
                    task.engineType == TorrentTaskEntity.ENGINE_SEEDR ||
                    task.engineType == TorrentTaskEntity.ENGINE_LOCAL
                ) {
                    metadataState.files.map { it.index }.toSet()
                } else {
                    selectedIndices
                }
                val selectedFiles = metadataState.files
                    .filter { it.index in effectiveSelection && it.sizeBytes > 0L }
                    .sortedBy { it.index }
                val totalSelectedBytes = selectedFiles.sumOf { it.sizeBytes }
                val pieceLength = metadataState.pieceLength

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

                val isMultiFileRolling = selectedFiles.size > 1 && task.deleteChunksAfterUpload
                if (isMultiFileRolling) {
                    val initialWindow = selectedFiles.take(FILE_FOCUS_WINDOW).map { it.index }.toSet()
                    torrentEngine.focusFiles(task.id, initialWindow)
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
                        "threshold=${thresholdBytes}B (${task.thresholdPercent}%) chunkSize=${chunkSize}B " +
                        "concurrency=$currentMaxUploads multiFileRolling=$isMultiFileRolling"
                )
                val bufferedState = torrentEngine.observeState(task.id).first { state ->
                    val contiguous = state.files.firstOrNull { it.index == firstFile.index }?.contiguousBytes ?: 0L
                    contiguous >= thresholdBytes || state.isCancelled || state.isPaused || state.errorMessage != null
                }
                val firstFileBuffered = (bufferedState.files.firstOrNull { it.index == firstFile.index }?.contiguousBytes ?: 0L) >= thresholdBytes
                if (!firstFileBuffered || bufferedState.isCancelled) {
                    checkEarlyExit(task.id, bufferedState)?.let { return@coroutineScope it }
                }
                CrashLogger.info(
                    TAG,
                    "Threshold reached task=${task.id} contiguous=${bufferedState.contiguousBytes}B -> starting uploads"
                )

                // Detect tasks started before threshold-sized chunk 0 (v1.0.3 and earlier) so resume
                // never shifts chunk boundaries and re-uploads already completed bytes.
                // Require chunk 0 to be present so a concurrent chunk 1 finishing before chunk 0
                // never falsely flips this flag and corrupts subsequent chunk offsets.
                val legacyFixedChunkLayout = isLegacyFixedChunkLayout(
                    firstFileIndex = firstFile.index,
                    completedChunks = completedChunks,
                    uploadedBytesCommitted = uploadedBytesCommitted,
                    chunkSizeBytes = chunkSize,
                    thresholdBytes = thresholdBytes
                )

                // Build deterministic chunk plan across all selected files.
                val filePlans = selectedFiles.map { file ->
                    val fileThreshold = computeThresholdBytes(
                        fileSizeBytes = file.sizeBytes,
                        thresholdPercent = task.thresholdPercent,
                        chunkSizeBytes = chunkSize
                    )
                    val firstChunk = if (file.index == firstFile.index && !legacyFixedChunkLayout) {
                        fileThreshold
                    } else {
                        chunkSize
                    }
                    val chunks = planChunks(
                        fileSizeBytes = file.sizeBytes,
                        chunkSizeBytes = chunkSize,
                        firstChunkBytes = firstChunk
                    )
                    file to chunks
                }
                if (legacyFixedChunkLayout) {
                    CrashLogger.info(
                        TAG,
                        "Using legacy fixed-chunk layout for resumed task=${task.id} (uploaded=${uploadedBytesCommitted}B)"
                    )
                }
                val fileChunkCounts = filePlans.associate { (file, chunks) -> file.index to chunks.size }
                val completedFileIndices = mutableSetOf<Int>()
                val releasedFileIndices = mutableSetOf<Int>()
                val stateMutex = Mutex()
                val inFlightBytes = ConcurrentHashMap<ChunkRef, Long>()
                val inFlightSpeeds = ConcurrentHashMap<ChunkRef, Long>()
                val chunkDir = File(task.saveDir, "$CHUNK_DIR_NAME/${task.id}").apply { mkdirs() }

                // Pre-mark any files that already have all chunks persisted on resume.
                for ((file, chunks) in filePlans) {
                    if (chunks.indices.all { ChunkRef(file.index, it) in completedChunks }) {
                        completedFileIndices += file.index
                    }
                }

                fun publishAggregateUploadProgress() {
                    val activeBytes = inFlightBytes.values.sum()
                    val activeSpeed = inFlightSpeeds.values.sum()
                    val total = (uploadedBytesCommitted + activeBytes).coerceAtMost(totalSelectedBytes)
                    updateProgress(task.id) {
                        it.copy(
                            uploadedBytes = total,
                            uploadSpeedBytesPerSec = activeSpeed
                        )
                    }
                }

                /**
                 * Releases finished multi-file entries once any shared boundary piece with the
                 * following file has already been uploaded to Telegram.
                 */
                suspend fun releaseEligibleFilesLocked() {
                    if (!isMultiFileRolling || pieceLength <= 0L) return
                    for (pos in 0 until selectedFiles.lastIndex) {
                        val file = selectedFiles[pos]
                        if (file.index !in completedFileIndices || file.index in releasedFileIndices) continue
                        val nextFile = selectedFiles[pos + 1]
                        val sharedNextBytes = sharedBoundaryBytesInNextFile(file, nextFile, pieceLength)
                        val nextChunks = filePlans[pos + 1].second
                        val nextUploadedContiguous = contiguousUploadedBytes(
                            fileIndex = nextFile.index,
                            chunks = nextChunks,
                            completedChunks = completedChunks
                        )
                        if (sharedNextBytes == 0L || nextUploadedContiguous >= sharedNextBytes) {
                            releasedFileIndices += file.index
                            // Only lower file priority while libtorrent is active; deleting files out from
                            // under a running handle triggers peer-read / disk-thread EOF ("End of file").
                            // Full saveDir & chunkDir cleanup still runs immediately once all chunks upload.
                            torrentEngine.releaseFile(task.id, file.index, deleteFile = false)
                        }
                    }
                }

                // Release any already-safe files from a prior resumed session.
                stateMutex.withLock { releaseEligibleFilesLocked() }

                setStatus(task.id, TorrentPipelineStatus.STREAMING, null)
                var earlyExitStatus: TorrentPipelineStatus? = null
                val uploadJobs = mutableListOf<Job>()

                coroutineScope {
                    outer@ for ((pos, pair) in filePlans.withIndex()) {
                        val (file, chunks) = pair
                        if (isMultiFileRolling) {
                            val window = selectedFiles.subList(
                                pos,
                                minOf(pos + FILE_FOCUS_WINDOW, selectedFiles.size)
                            ).map { it.index }.toSet()
                            torrentEngine.focusFiles(task.id, window)
                        }

                        val chunkCount = chunks.size
                        for ((chunkIndex, range) in chunks.withIndex()) {
                            val ref = ChunkRef(file.index, chunkIndex)
                            val alreadyDone = stateMutex.withLock { ref in completedChunks }
                            if (alreadyDone) continue

                            val requiredContiguous = range.offset + range.size
                            val readyState = torrentEngine.observeState(task.id).first { state ->
                                val contiguous = state.files.firstOrNull { it.index == file.index }?.contiguousBytes ?: 0L
                                contiguous >= requiredContiguous ||
                                    state.isCancelled ||
                                    state.isPaused ||
                                    state.errorMessage != null
                            }
                            val chunkReady = (readyState.files.firstOrNull { it.index == file.index }?.contiguousBytes ?: 0L) >= requiredContiguous
                            if (!chunkReady || readyState.isCancelled) {
                                val exit = checkEarlyExit(task.id, readyState)
                                if (exit != null) {
                                    earlyExitStatus = exit
                                    break@outer
                                }
                            }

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
                            val isWholeFile = chunkCount == 1 && range.offset == 0L && range.size == file.sizeBytes
                            val chunkFile = if (isWholeFile) sourceFile else File(chunkDir, partName)

                            // Acquire concurrency slot before slicing so disk never buffers excessive temp chunks.
                            acquireUploadSlot()
                            val job = launch {
                                try {
                                    if (!isWholeFile) {
                                        ensureFreeSpace(chunkDir, range.size)
                                        sliceChunk(sourceFile, range.offset, range.size, chunkFile)
                                    }
                                    if (chunkFile.length() <= 0L) {
                                        error("Sliced chunk $partName is empty (offset=${range.offset}, expected=${range.size})")
                                    }
                                    if (chunkFile.length() != range.size) {
                                        error("Sliced chunk size mismatch for $partName: ${chunkFile.length()} != ${range.size}")
                                    }
                                    CrashLogger.info(
                                        TAG,
                                        "Uploading $partName (${chunkIndex + 1}/$chunkCount, ${range.size}B @ ${range.offset}) task=${task.id}"
                                    )
                                    val doc = uploadChunkWithRetry(
                                        task = task,
                                        infoHash = metadataState.infoHash,
                                        file = file,
                                        chunkFile = chunkFile,
                                        partName = partName,
                                        chunkRef = ref,
                                        chunkIndex = chunkIndex,
                                        chunkCount = chunkCount,
                                        chunkOffset = range.offset,
                                        chunkSize = range.size,
                                        onProgress = { bytes, speed ->
                                            inFlightBytes[ref] = bytes
                                            inFlightSpeeds[ref] = speed
                                            publishAggregateUploadProgress()
                                        }
                                    )

                                    if (doc.sizeBytes > 0L && doc.sizeBytes != chunkFile.length()) {
                                        error("Uploaded size mismatch: ${doc.sizeBytes} != ${chunkFile.length()}")
                                    }

                                    inFlightBytes.remove(ref)
                                    inFlightSpeeds.remove(ref)
                                    stateMutex.withLock {
                                        completedChunks += ref
                                        uploadedBytesCommitted = (uploadedBytesCommitted + range.size)
                                            .coerceAtMost(totalSelectedBytes)
                                        val totalForFile = fileChunkCounts[file.index] ?: chunkCount
                                        val allDoneForFile = (0 until totalForFile)
                                            .all { ChunkRef(file.index, it) in completedChunks }
                                        if (allDoneForFile) {
                                            completedFileIndices += file.index
                                        }
                                        CrashLogger.info(
                                            TAG,
                                            "Uploaded $partName (${chunkIndex + 1}/$chunkCount) totalUploaded=${uploadedBytesCommitted}B task=${task.id}"
                                        )
                                        torrentTaskDao.updateUploadProgress(
                                            id = task.id,
                                            uploadedBytes = uploadedBytesCommitted,
                                            uploadedChunkIndices = ChunkRef.encodeSet(completedChunks),
                                            updatedAt = clock()
                                        )
                                        publishAggregateUploadProgress()
                                        releaseEligibleFilesLocked()
                                    }
                                } finally {
                                    inFlightBytes.remove(ref)
                                    inFlightSpeeds.remove(ref)
                                    if (!isWholeFile && task.deleteChunksAfterUpload) {
                                        chunkFile.delete()
                                    }
                                    withContext(NonCancellable) {
                                        releaseUploadSlot()
                                    }
                                }
                            }
                            uploadJobs += job
                        }
                    }

                    if (earlyExitStatus != null) {
                        uploadJobs.forEach { it.cancel() }
                    }
                    uploadJobs.forEach { it.join() }
                }

                earlyExitStatus?.let { return@coroutineScope it }

                val missingChunks = buildList {
                    for ((file, chunks) in filePlans) {
                        for (idx in chunks.indices) {
                            val ref = ChunkRef(file.index, idx)
                            if (ref !in completedChunks) add(ref.encode())
                        }
                    }
                }
                if (missingChunks.isNotEmpty()) {
                    val msg = "Upload incomplete — missing chunk(s): ${missingChunks.joinToString(", ")}"
                    CrashLogger.error(TAG, "$msg task=${task.id}")
                    setStatus(task.id, TorrentPipelineStatus.FAILED, msg)
                    return@coroutineScope TorrentPipelineStatus.FAILED
                }

                setStatus(task.id, TorrentPipelineStatus.FINALIZING, null)
                // Once every chunk is safely uploaded to Telegram, always remove the local copy
                // and temporary chunk/torrent artifacts from app cache.
                chunkDir.deleteRecursively()
                torrentEngine.cancel(task.id, deleteFiles = true)
                File(task.saveDir).deleteRecursively()
                if (task.isTorrentFile) {
                    val sourceFile = File(task.sourceUri)
                    if (sourceFile.parentFile?.name == "imported_torrents") {
                        sourceFile.delete()
                    }
                }
                CrashLogger.info(TAG, "Cleaned up local cache for completed task=${task.id}")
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
        chunkRef: ChunkRef,
        chunkIndex: Int,
        chunkCount: Int,
        chunkOffset: Long,
        chunkSize: Long,
        onProgress: (transferredBytes: Long, smoothedSpeedBytesPerSec: Long) -> Unit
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
                    onProgress = onProgress
                ) ?: throw IllegalStateException("Telegram returned no document for $partName")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                onProgress(0L, 0L)
                if (attempt >= MAX_UPLOAD_ATTEMPTS) break
                val floodWaitMs = parseFloodWaitSeconds(e.message)?.let { (it + 1L) * 1000L }
                val backoffMs = floodWaitMs
                    ?: (INITIAL_RETRY_BACKOFF_MS * (1L shl (attempt - 1))).coerceAtMost(30_000L)
                CrashLogger.error(
                    TAG,
                    "Chunk ${chunkRef.encode()} attempt $attempt/$MAX_UPLOAD_ATTEMPTS failed for $partName, retrying in ${backoffMs}ms",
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
        onProgress: (transferredBytes: Long, smoothedSpeedBytesPerSec: Long) -> Unit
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
                    onProgress(event.transferredBytes, smoothedSpeed)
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
        private const val MAX_UPLOAD_ATTEMPTS = 5
        private const val INITIAL_RETRY_BACKOFF_MS = 2_000L
        private const val MIN_FREE_SPACE_BUFFER_BYTES = 32L * 1024L * 1024L
        private const val FILE_FOCUS_WINDOW = 2
        const val DEFAULT_MAX_CONCURRENT_UPLOADS = 2
        const val MAX_CONCURRENT_UPLOADS = 3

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

        /**
         * Returns how many leading bytes of [next] share the final piece of [current].
         * Deleting [current] is safe only after those bytes in [next] have been uploaded.
         */
        fun sharedBoundaryBytesInNextFile(
            current: TorrentFileInfo,
            next: TorrentFileInfo,
            pieceLength: Long
        ): Long {
            if (pieceLength <= 0L || current.sizeBytes <= 0L || next.sizeBytes <= 0L) return 0L
            val currentEnd = current.torrentOffset + current.sizeBytes
            val lastPieceIdx = (currentEnd - 1L) / pieceLength
            val nextFirstPieceIdx = next.torrentOffset / pieceLength
            if (lastPieceIdx != nextFirstPieceIdx) return 0L
            val pieceEnd = (lastPieceIdx + 1L) * pieceLength
            val nextEnd = next.torrentOffset + next.sizeBytes
            return (minOf(pieceEnd, nextEnd) - next.torrentOffset).coerceAtLeast(0L)
        }

        /** Contiguous uploaded bytes starting from offset 0 of [fileIndex]. */
        fun contiguousUploadedBytes(
            fileIndex: Int,
            chunks: List<ChunkRange>,
            completedChunks: Set<ChunkRef>
        ): Long {
            var total = 0L
            for ((idx, range) in chunks.withIndex()) {
                if (ChunkRef(fileIndex, idx) !in completedChunks) break
                total += range.size
            }
            return total
        }

        /**
         * Returns true only when a resumed task clearly used the old fixed-chunk layout
         * (chunk 0 itself was uploaded at full [chunkSizeBytes], not [thresholdBytes]).
         */
        fun isLegacyFixedChunkLayout(
            firstFileIndex: Int,
            completedChunks: Set<ChunkRef>,
            uploadedBytesCommitted: Long,
            chunkSizeBytes: Long,
            thresholdBytes: Long
        ): Boolean =
            completedChunks.isNotEmpty() &&
                ChunkRef(firstFileIndex, 0) in completedChunks &&
                thresholdBytes < chunkSizeBytes &&
                uploadedBytesCommitted == completedChunks.size.toLong() * chunkSizeBytes
    }
}
