package com.streamrelay.torrent.core.seedr

import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.torrent.TorrentEngine
import com.streamrelay.torrent.core.torrent.TorrentFileInfo
import com.streamrelay.torrent.core.torrent.TorrentRequest
import com.streamrelay.torrent.core.torrent.TorrentState
import com.streamrelay.torrent.data.local.AppPreferences
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * [TorrentEngine] backed by Seedr.cc cloud fetching + resumable HTTPS streaming download.
 *
 * Designed for free Seedr accounts (2 GB cloud quota):
 * - Enforces available cloud space / 2 GB cap before adding a torrent.
 * - Polls Seedr until the cloud fetch completes, then downloads audio files sequentially
 *   with HTTP Range resume and live `contiguousBytes` updates so Telegram uploads start at 5%.
 * - Automatically deletes the Seedr folder/files after Telegram upload finishes (when enabled)
 *   so the 2 GB free slot stays available.
 */
class SeedrEngine(
    private val seedrClient: SeedrClient,
    private val appPreferences: AppPreferences
) : TorrentEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val states = ConcurrentHashMap<String, MutableStateFlow<TorrentState>>()
    private val tasks = ConcurrentHashMap<String, SeedrTask>()

    private data class SeedrTask(
        val request: TorrentRequest,
        val infoHash: String?,
        var job: Job? = null,
        @Volatile var paused: Boolean = false,
        @Volatile var cancelled: Boolean = false,
        @Volatile var seedrTorrentId: Long? = null,
        @Volatile var seedrFolderId: Long? = null,
        @Volatile var seedrFileIds: List<Long> = emptyList(),
        val filePaths: MutableMap<Int, String> = ConcurrentHashMap()
    )

    override suspend fun start(request: TorrentRequest) = withContext(Dispatchers.IO) {
        val stateFlow = states.getOrPut(request.taskId) {
            MutableStateFlow(
                TorrentState(
                    taskId = request.taskId,
                    selectedFileIndices = request.selectedFileIndices
                )
            )
        }
        stateFlow.value = stateFlow.value.copy(
            isPaused = false,
            isCancelled = false,
            errorMessage = null
        )

        val prev = tasks[request.taskId]
        if (prev?.job?.isActive == true) return@withContext

        val task = prev?.apply {
            paused = false
            cancelled = false
        } ?: SeedrTask(
            request = request,
            infoHash = extractMagnetInfoHash(request.sourceUri)
        ).also { tasks[request.taskId] = it }

        task.job = scope.launch {
            runSeedrPipeline(task, stateFlow)
        }
    }

    override suspend fun pause(taskId: String): Unit = withContext(Dispatchers.IO) {
        val task = tasks[taskId] ?: return@withContext
        task.paused = true
        task.job?.cancel()
        states[taskId]?.let { flow ->
            flow.value = flow.value.copy(isPaused = true, downloadSpeedBytesPerSec = 0L)
        }
    }

    override suspend fun resume(taskId: String) = withContext(Dispatchers.IO) {
        val task = tasks[taskId] ?: return@withContext
        start(task.request)
    }

    override suspend fun cancel(taskId: String, deleteFiles: Boolean) = withContext(Dispatchers.IO) {
        val task = tasks.remove(taskId)
        if (task != null) {
            task.cancelled = true
            task.job?.cancel()
            val prefs = appPreferences.prefs.first()
            if (deleteFiles && prefs.hasSeedr && prefs.seedrAutoDelete) {
                cleanupSeedrRemote(prefs.seedrAccessToken, task)
            }
            if (deleteFiles) {
                File(task.request.saveDir).deleteRecursively()
            }
        }
        states[taskId]?.let { flow ->
            flow.value = flow.value.copy(isCancelled = true, downloadSpeedBytesPerSec = 0L)
        }
        if (deleteFiles) {
            states.remove(taskId)
        }
    }

    override suspend fun selectFiles(taskId: String, indices: Set<Int>) = Unit

    override suspend fun focusFiles(taskId: String, activeFileIndices: Set<Int>) = Unit

    override suspend fun releaseFile(taskId: String, fileIndex: Int, deleteFile: Boolean) = Unit

    override fun observeState(taskId: String): Flow<TorrentState> =
        states.getOrPut(taskId) { MutableStateFlow(TorrentState(taskId = taskId)) }.asStateFlow()

    override suspend fun resolveFilePath(taskId: String, fileIndex: Int): String? =
        tasks[taskId]?.filePaths?.get(fileIndex)

    private suspend fun runSeedrPipeline(
        task: SeedrTask,
        stateFlow: MutableStateFlow<TorrentState>
    ) {
        try {
            val prefs = appPreferences.prefs.first()
            val token = prefs.seedrAccessToken.trim()
            if (token.isEmpty()) {
                fail(stateFlow, "Connect your Seedr account in Settings first.")
                return
            }

            // 1. Check account quota and match any already-existing torrent/folder for this task.
            val rootBefore = seedrClient.getRootFolder(token)
            appPreferences.updateSeedrQuota(rootBefore.spaceMaxBytes, rootBefore.spaceUsedBytes)
            val effectiveMax = minOf(rootBefore.spaceMaxBytes, SEEDR_FREE_LIMIT_BYTES)
            val effectiveFree = if (rootBefore.spaceMaxBytes <= SEEDR_FREE_LIMIT_BYTES) {
                (effectiveMax - rootBefore.spaceUsedBytes).coerceAtLeast(0L)
            } else {
                rootBefore.availableBytes
            }

            // 2. Match an already-existing folder/torrent in Seedr before quota checks or re-adding on resume.
            val knownFolderIdsBefore = rootBefore.folders.map { it.id }.toSet()
            var targetFolderId = task.seedrFolderId
            var targetTorrentId = task.seedrTorrentId
            var targetTitle = stateFlow.value.name
            var matchedExistingTorrent = targetTorrentId?.let { id ->
                rootBefore.torrents.firstOrNull { it.id == id }
            }
            var matchedExistingFolder = targetFolderId?.let { id ->
                rootBefore.folders.firstOrNull { it.id == id }
            }

            if (matchedExistingTorrent == null && matchedExistingFolder == null && task.infoHash != null) {
                matchedExistingTorrent = rootBefore.torrents.firstOrNull {
                    it.hash?.equals(task.infoHash, ignoreCase = true) == true
                }
                if (matchedExistingTorrent != null) {
                    targetTorrentId = matchedExistingTorrent.id
                    targetTitle = matchedExistingTorrent.name.ifBlank { targetTitle }
                }
            }
            if (matchedExistingTorrent == null && matchedExistingFolder == null && targetTitle.isNotBlank()) {
                matchedExistingFolder = rootBefore.folders.firstOrNull {
                    it.name.equals(targetTitle, ignoreCase = true)
                }
                if (matchedExistingFolder != null) {
                    targetFolderId = matchedExistingFolder.id
                }
            }

            val knownTotal = stateFlow.value.totalSizeBytes
            if (knownTotal > 0L) {
                val effectiveUsedBefore = effectiveSpaceUsedExcludingSelf(
                    root = rootBefore,
                    selfTorrentId = matchedExistingTorrent?.id ?: targetTorrentId,
                    selfFolderId = matchedExistingFolder?.id ?: targetFolderId,
                    selfSizeBytes = maxOf(
                        knownTotal,
                        matchedExistingTorrent?.sizeBytes ?: 0L,
                        matchedExistingFolder?.sizeBytes ?: 0L
                    )
                )
                val rejection = checkFreeLimit(knownTotal, rootBefore.spaceMaxBytes, effectiveUsedBefore)
                if (rejection != null) {
                    fail(stateFlow, rejection)
                    return
                }
            }

            if (targetFolderId == null && targetTorrentId == null) {
                if (effectiveFree <= 1024L * 1024L) {
                    fail(stateFlow, "Seedr cloud storage is full (${formatMb(rootBefore.spaceUsedBytes)} / ${formatMb(rootBefore.spaceMaxBytes)}). Free space on seedr.cc and retry.")
                    return
                }
                CrashLogger.info(TAG, "Adding task=${task.request.taskId} to Seedr (free=${formatMb(effectiveFree)})")
                val addRes = if (task.request.isTorrentFile) {
                    val file = File(task.request.sourceUri)
                    if (!file.exists()) {
                        fail(stateFlow, "Torrent file not found: ${file.name}")
                        return
                    }
                    seedrClient.addTorrentFile(token, file)
                } else {
                    seedrClient.addMagnet(token, task.request.sourceUri)
                }
                if (addRes.error != null) {
                    fail(stateFlow, mapSeedrError(addRes.error))
                    return
                }
                targetTorrentId = addRes.torrentId
                targetTitle = addRes.title
                task.seedrTorrentId = targetTorrentId
            }

            // 3. Poll Seedr until the cloud torrent finishes downloading and appears as a folder.
            var resolvedFiles: List<SeedrFileItem> = emptyList()
            while (scope.isActive && !task.paused && !task.cancelled) {
                val root = seedrClient.getRootFolder(token)
                appPreferences.updateSeedrQuota(root.spaceMaxBytes, root.spaceUsedBytes)

                val activeTorrent = root.torrents.firstOrNull { t ->
                    (targetTorrentId != null && t.id == targetTorrentId) ||
                        (task.infoHash != null && t.hash?.equals(task.infoHash, ignoreCase = true) == true)
                }

                if (activeTorrent != null) {
                    if (activeTorrent.sizeBytes > 0L) {
                        // Seedr counts active/queued torrents in space_used immediately; exclude this torrent's own reservation.
                        val effectiveUsed = effectiveSpaceUsedExcludingSelf(
                            root = root,
                            selfTorrentId = activeTorrent.id,
                            selfSizeBytes = activeTorrent.sizeBytes
                        )
                        val rejection = checkFreeLimit(activeTorrent.sizeBytes, root.spaceMaxBytes, effectiveUsed)
                        if (rejection != null) {
                            val deleted = seedrClient.deleteItems(token, listOf(SeedrDeleteEntry("torrent", activeTorrent.id)))
                            if (!deleted) {
                                CrashLogger.error(TAG, "Failed to delete over-limit Seedr torrent id=${activeTorrent.id}")
                            }
                            runCatching {
                                val refreshed = seedrClient.getRootFolder(token)
                                appPreferences.updateSeedrQuota(refreshed.spaceMaxBytes, refreshed.spaceUsedBytes)
                            }
                            fail(stateFlow, rejection)
                            return
                        }
                    }
                    targetTitle = activeTorrent.name.ifBlank { targetTitle }
                    stateFlow.value = stateFlow.value.copy(
                        infoHash = task.infoHash ?: activeTorrent.hash,
                        name = targetTitle,
                        totalSizeBytes = activeTorrent.sizeBytes,
                        downloadedBytes = ((activeTorrent.sizeBytes * activeTorrent.progressPercent) / 100.0).toLong(),
                        peers = 1
                    )
                    delay(POLL_INTERVAL_MS)
                    continue
                }

                // Torrent disappeared from active list -> locate its completed folder!
                val folder = (targetFolderId?.let { id -> root.folders.firstOrNull { it.id == id } })
                    ?: root.folders.firstOrNull {
                        targetTitle.isNotBlank() && it.name.equals(targetTitle, ignoreCase = true)
                    }
                    ?: root.folders.firstOrNull { it.id !in knownFolderIdsBefore }
                    ?: if (root.folders.size == 1 && root.torrents.isEmpty()) root.folders.first() else null

                if (folder != null) {
                    targetFolderId = folder.id
                    task.seedrFolderId = folder.id
                    targetTitle = folder.name.ifBlank { targetTitle }
                    val allFiles = seedrClient.collectFilesRecursive(token, folder.id)
                    if (allFiles.isNotEmpty()) {
                        resolvedFiles = filterSelectedOrAudio(allFiles, task.request.selectedFilePaths)
                        break
                    }
                }

                // Single-file torrents may land directly in root.files!
                if (root.torrents.isEmpty() && targetTitle.isNotBlank()) {
                    val rootFile = root.files.firstOrNull {
                        it.name.contains(targetTitle.take(18), ignoreCase = true)
                    }
                    if (rootFile != null) {
                        resolvedFiles = listOf(rootFile)
                        break
                    }
                }

                delay(POLL_INTERVAL_MS)
            }

            if (task.paused || task.cancelled) return
            if (resolvedFiles.isEmpty()) {
                fail(stateFlow, "Seedr finished, but no downloadable files were found.")
                return
            }

            val totalSize = resolvedFiles.sumOf { it.sizeBytes }
            val limitRejection = checkFreeLimit(totalSize, rootBefore.spaceMaxBytes, 0L)
            if (limitRejection != null) {
                fail(stateFlow, limitRejection)
                return
            }

            task.seedrFileIds = resolvedFiles.map { it.id }
            val saveDir = File(task.request.saveDir).apply { mkdirs() }
            var runningOffset = 0L
            val fileInfos = resolvedFiles.mapIndexed { idx, item ->
                val localFile = File(saveDir, item.relativePath.ifBlank { item.name })
                task.filePaths[idx] = localFile.absolutePath
                val info = TorrentFileInfo(
                    index = idx,
                    path = item.relativePath.ifBlank { item.name },
                    name = item.name,
                    sizeBytes = item.sizeBytes,
                    torrentOffset = runningOffset
                )
                runningOffset += item.sizeBytes
                info
            }

            stateFlow.value = stateFlow.value.copy(
                infoHash = task.infoHash,
                name = targetTitle.ifBlank { resolvedFiles.first().name },
                hasMetadata = true,
                files = fileInfos,
                selectedFileIndices = fileInfos.map { it.index }.toSet(),
                totalSizeBytes = totalSize,
                downloadedBytes = 0L,
                contiguousBytes = 0L,
                peers = 1
            )

            // 4. Download each file sequentially with HTTP Range resume so Telegram streaming kicks in at 5%.
            var completedPrevBytes = 0L
            for ((idx, item) in resolvedFiles.withIndex()) {
                if (task.paused || task.cancelled) return
                val targetFile = File(task.filePaths[idx]!!)
                targetFile.parentFile?.mkdirs()

                var downloaded = if (targetFile.exists()) targetFile.length().coerceAtMost(item.sizeBytes) else 0L
                if (downloaded < item.sizeBytes) {
                    val downloadUrl = seedrClient.fetchFileDownloadUrl(token, item.id)
                    downloadWithRangeResume(
                        url = downloadUrl,
                        targetFile = targetFile,
                        expectedSize = item.sizeBytes,
                        initialBytes = downloaded,
                        isCancelled = { task.paused || task.cancelled },
                        onProgress = { curBytes, speed ->
                            downloaded = curBytes
                            val updatedFiles = stateFlow.value.files.map { fi ->
                                if (fi.index == idx) {
                                    fi.copy(contiguousBytes = curBytes, downloadedBytes = curBytes)
                                } else {
                                    fi
                                }
                            }
                            stateFlow.value = stateFlow.value.copy(
                                files = updatedFiles,
                                downloadedBytes = (completedPrevBytes + curBytes).coerceAtMost(totalSize),
                                contiguousBytes = (completedPrevBytes + curBytes).coerceAtMost(totalSize),
                                downloadSpeedBytesPerSec = speed
                            )
                        }
                    )
                } else {
                    val updatedFiles = stateFlow.value.files.map { fi ->
                        if (fi.index == idx) fi.copy(contiguousBytes = item.sizeBytes, downloadedBytes = item.sizeBytes) else fi
                    }
                    stateFlow.value = stateFlow.value.copy(
                        files = updatedFiles,
                        downloadedBytes = (completedPrevBytes + item.sizeBytes).coerceAtMost(totalSize),
                        contiguousBytes = (completedPrevBytes + item.sizeBytes).coerceAtMost(totalSize)
                    )
                }
                completedPrevBytes += item.sizeBytes
            }

            if (!task.paused && !task.cancelled) {
                stateFlow.value = stateFlow.value.copy(
                    downloadedBytes = totalSize,
                    contiguousBytes = totalSize,
                    downloadSpeedBytesPerSec = 0L,
                    isFinished = true
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrashLogger.error(TAG, "Seedr pipeline error for ${task.request.taskId}", e)
            fail(stateFlow, e.message ?: "Seedr transfer failed")
        }
    }

    private fun downloadWithRangeResume(
        url: String,
        targetFile: File,
        expectedSize: Long,
        initialBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, speedBytesPerSec: Long) -> Unit
    ) {
        val reqBuilder = Request.Builder().url(url).get()
        if (initialBytes > 0L) {
            reqBuilder.header("Range", "bytes=$initialBytes-")
        }
        seedrClient.httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                throw IOException("Seedr download failed (HTTP ${resp.code})")
            }
            val startOffset = if (resp.code == 206) initialBytes else 0L
            val body = resp.body ?: throw IOException("Seedr returned empty file body")
            RandomAccessFile(targetFile, "rw").use { raf ->
                raf.seek(startOffset)
                var total = startOffset
                var lastSampleMs = System.currentTimeMillis()
                var lastSampleBytes = total
                var speed = 0L
                val buf = ByteArray(256 * 1024)
                body.byteStream().use { input ->
                    while (!isCancelled()) {
                        val read = input.read(buf)
                        if (read == -1) break
                        raf.write(buf, 0, read)
                        total += read
                        val now = System.currentTimeMillis()
                        val dt = now - lastSampleMs
                        if (dt >= 400L) {
                            val instant = ((total - lastSampleBytes) * 1000L) / dt
                            speed = if (speed == 0L) instant else (speed * 7L + instant * 3L) / 10L
                            lastSampleMs = now
                            lastSampleBytes = total
                            onProgress(total.coerceAtMost(if (expectedSize > 0L) expectedSize else total), speed)
                        }
                    }
                }
                if (!isCancelled()) {
                    onProgress(total.coerceAtMost(if (expectedSize > 0L) expectedSize else total), 0L)
                }
            }
        }
    }

    private suspend fun cleanupSeedrRemote(token: String, task: SeedrTask) {
        val toDelete = buildList {
            task.seedrFolderId?.let { add(SeedrDeleteEntry("folder", it)) }
            task.seedrTorrentId?.let { add(SeedrDeleteEntry("torrent", it)) }
            if (task.seedrFolderId == null && task.seedrFileIds.isNotEmpty()) {
                task.seedrFileIds.forEach { add(SeedrDeleteEntry("file", it)) }
            }
        }
        if (toDelete.isNotEmpty()) {
            CrashLogger.info(TAG, "Cleaning up ${toDelete.size} Seedr item(s) for task=${task.request.taskId}")
            val deleted = seedrClient.deleteItems(token, toDelete)
            if (!deleted) {
                CrashLogger.error(TAG, "Seedr cleanup delete returned failure for task=${task.request.taskId}")
            }
            runCatching {
                val root = seedrClient.getRootFolder(token)
                appPreferences.updateSeedrQuota(root.spaceMaxBytes, root.spaceUsedBytes)
            }
        }
    }

    private fun fail(flow: MutableStateFlow<TorrentState>, message: String) {
        flow.value = flow.value.copy(errorMessage = message, downloadSpeedBytesPerSec = 0L)
    }

    private fun mapSeedrError(raw: String): String = when {
        raw.contains("space", ignoreCase = true) || raw.contains("not_enough", ignoreCase = true) ->
            "Not enough Seedr space (free plan limit is 2 GB). Delete old files on seedr.cc or use Direct P2P."
        raw.contains("parsing", ignoreCase = true) -> "Seedr could not parse this magnet/torrent."
        else -> raw
    }

    private fun formatMb(bytes: Long): String = "${bytes / (1024L * 1024L)} MB"

    private fun extractMagnetInfoHash(uri: String): String? {
        Regex("xt=urn:btih:([A-Fa-f0-9]{40})").find(uri)?.groupValues?.getOrNull(1)?.let {
            return it.lowercase()
        }
        return null
    }

    companion object {
        private const val TAG = "SeedrEngine"
        private const val POLL_INTERVAL_MS = 3_000L

        private val AUDIO_EXTS = setOf("m4b", "mp3", "m4a", "flac", "ogg", "opus", "aac", "wav", "wma")

        /**
         * Returns Seedr `space_used` excluding the reservation attributed to this task's own
         * active torrent/folder, without ever under-counting other items on the account.
         */
        internal fun effectiveSpaceUsedExcludingSelf(
            root: SeedrFolderContents,
            selfTorrentId: Long? = null,
            selfFolderId: Long? = null,
            selfFileIds: Set<Long> = emptySet(),
            selfSizeBytes: Long = 0L
        ): Long {
            if (selfTorrentId == null && selfFolderId == null && selfFileIds.isEmpty()) {
                return root.spaceUsedBytes
            }
            val cap = selfSizeBytes.coerceAtLeast(0L)
            if (cap == 0L) return root.spaceUsedBytes
            val otherItemsSum =
                root.torrents.filter { it.id != selfTorrentId }.sumOf { it.sizeBytes } +
                    root.folders.filter { it.id != selfFolderId }.sumOf { it.sizeBytes } +
                    root.files.filter { it.id !in selfFileIds }.sumOf { it.sizeBytes }
            val selfReserved = (root.spaceUsedBytes - otherItemsSum).coerceIn(0L, cap)
            return (root.spaceUsedBytes - selfReserved).coerceAtLeast(0L)
        }

        /** Returns error message if [sizeBytes] exceeds Seedr's free 2 GB limit or available space. */
        internal fun checkFreeLimit(
            sizeBytes: Long,
            spaceMaxBytes: Long,
            spaceUsedBytes: Long
        ): String? {
            if (sizeBytes <= 0L) return null
            if (spaceMaxBytes <= SEEDR_FREE_LIMIT_BYTES && sizeBytes > SEEDR_FREE_LIMIT_BYTES) {
                return "Full torrent is larger than Seedr free tier's 2 GB limit. Seedr fetches the whole torrent before filtering — use Direct P2P to download only selected folders."
            }
            val available = (spaceMaxBytes - spaceUsedBytes).coerceAtLeast(0L)
            if (sizeBytes > available) {
                val needMb = sizeBytes / (1024L * 1024L)
                val availMb = available / (1024L * 1024L)
                return "Not enough Seedr space ($availMb MB free, need $needMb MB for full torrent). Use Direct P2P or free space on seedr.cc."
            }
            return null
        }

        internal fun filterSelectedOrAudio(
            files: List<SeedrFileItem>,
            selectedPaths: Set<String>
        ): List<SeedrFileItem> {
            if (selectedPaths.isEmpty()) return pickAudioOrAll(files)
            val normSelected = selectedPaths
                .map { it.replace('\\', '/').trim('/').lowercase() }
                .filter { it.isNotBlank() }
                .toSet()
            if (normSelected.isEmpty()) return pickAudioOrAll(files)

            val selectedSuffixes = normSelected.mapNotNull { path ->
                val idx = path.indexOf('/')
                if (idx >= 0 && idx < path.lastIndex) path.substring(idx + 1) else null
            }.toSet()
            val selectedNames = normSelected.map { it.substringAfterLast('/') }.toSet()

            val exact = files.filter { item ->
                val rel = item.relativePath.ifBlank { item.name }.replace('\\', '/').trim('/').lowercase()
                rel in normSelected
            }
            if (exact.isNotEmpty()) return exact.sortedBy { it.relativePath.lowercase() }

            // Seedr often strips or wraps the top-level torrent folder name.
            val suffix = files.filter { item ->
                val rel = item.relativePath.ifBlank { item.name }.replace('\\', '/').trim('/').lowercase()
                val stripped = rel.indexOf('/').let { if (it >= 0 && it < rel.lastIndex) rel.substring(it + 1) else rel }
                stripped in selectedSuffixes ||
                    rel in selectedSuffixes ||
                    stripped in normSelected ||
                    normSelected.any { it.endsWith("/$rel") || rel.endsWith("/$it") }
            }
            if (suffix.isNotEmpty()) return suffix.sortedBy { it.relativePath.lowercase() }

            val byName = files.filter { item -> item.name.lowercase() in selectedNames }
            return (byName.ifEmpty { pickAudioOrAll(files) }).sortedBy { it.relativePath.lowercase() }
        }

        internal fun pickAudioOrAll(files: List<SeedrFileItem>): List<SeedrFileItem> {
            val audio = files.filter { item ->
                val ext = item.name.substringAfterLast('.', "").lowercase()
                ext in AUDIO_EXTS
            }
            return (audio.ifEmpty { files }).sortedBy { it.relativePath.lowercase() }
        }
    }
}
