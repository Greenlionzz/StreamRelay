package com.streamrelay.torrent.core.torrent

import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.PieceFinishedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.settings_pack

/**
 * Android [TorrentEngine] backed by libtorrent4j `SessionManager`.
 * All libtorrent4j types are strictly confined to this package.
 */
class LibTorrentEngine : TorrentEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionLock = Any()

    @Volatile
    private var session: SessionManager? = null

    private val handles = ConcurrentHashMap<String, TaskHandle>()
    private val states = ConcurrentHashMap<String, MutableStateFlow<TorrentState>>()

    private data class TaskHandle(
        val taskId: String,
        val infoHash: String,
        val saveDir: File,
        var selectedFileIndices: Set<Int>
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

        val mgr = ensureSessionStarted()
        val saveDir = File(request.saveDir).apply { mkdirs() }

        try {
            if (request.isTorrentFile) {
                val torrentFile = File(request.sourceUri)
                if (!torrentFile.exists()) {
                    stateFlow.value = stateFlow.value.copy(
                        errorMessage = "Torrent file not found: ${torrentFile.name}"
                    )
                    return@withContext
                }
                val info = TorrentInfo(torrentFile)
                val infoHashHex = info.infoHash().toHex()
                val priorities = buildFilePriorities(info.numFiles(), request.selectedFileIndices)
                handles[request.taskId] = TaskHandle(
                    taskId = request.taskId,
                    infoHash = infoHashHex,
                    saveDir = saveDir,
                    selectedFileIndices = request.selectedFileIndices
                )
                mgr.download(info, saveDir, null, priorities, null, TorrentFlags.SEQUENTIAL_DOWNLOAD)
                val handle = findHandle(mgr, infoHashHex)
                if (handle != null && handle.isValid) {
                    applyStrictSequentialPriorities(handle, request.selectedFileIndices)
                    publishSnapshot(request.taskId, handle)
                }
            } else {
                val magnetUri = request.sourceUri.trim()
                val hashHex = extractMagnetInfoHash(magnetUri) ?: run {
                    stateFlow.value = stateFlow.value.copy(errorMessage = "Invalid magnet URI")
                    return@withContext
                }
                handles[request.taskId] = TaskHandle(
                    taskId = request.taskId,
                    infoHash = hashHex,
                    saveDir = saveDir,
                    selectedFileIndices = request.selectedFileIndices
                )
                mgr.download(magnetUri, saveDir, TorrentFlags.SEQUENTIAL_DOWNLOAD)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start torrent ${request.taskId}", e)
            stateFlow.value = stateFlow.value.copy(errorMessage = e.message ?: "Torrent start failed")
        }
    }

    override suspend fun pause(taskId: String) = withContext(Dispatchers.IO) {
        val handle = getValidHandle(taskId) ?: return@withContext
        handle.pause()
        publishSnapshot(taskId, handle)
    }

    override suspend fun resume(taskId: String) = withContext(Dispatchers.IO) {
        val handle = getValidHandle(taskId) ?: return@withContext
        handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        handle.resume()
        publishSnapshot(taskId, handle)
    }

    override suspend fun cancel(taskId: String, deleteFiles: Boolean): Unit = withContext(Dispatchers.IO) {
        val task = handles.remove(taskId)
        val mgr = session
        if (task != null && mgr != null && mgr.isRunning) {
            val handle = findHandle(mgr, task.infoHash)
            if (handle != null && handle.isValid) {
                if (deleteFiles) {
                    mgr.remove(handle, SessionHandle.DELETE_FILES)
                } else {
                    mgr.remove(handle)
                }
            }
        }
        states[taskId]?.let { flow ->
            flow.value = flow.value.copy(isCancelled = true, downloadSpeedBytesPerSec = 0L)
        }
    }

    override suspend fun selectFiles(taskId: String, indices: Set<Int>) = withContext(Dispatchers.IO) {
        val task = handles[taskId] ?: return@withContext
        task.selectedFileIndices = indices
        val handle = getValidHandle(taskId) ?: return@withContext
        val info = handle.torrentFile() ?: return@withContext
        handle.prioritizeFiles(buildFilePriorities(info.numFiles(), indices))
        applyStrictSequentialPriorities(handle, indices)
        publishSnapshot(taskId, handle)
    }

    override fun observeState(taskId: String): Flow<TorrentState> =
        states.getOrPut(taskId) { MutableStateFlow(TorrentState(taskId = taskId)) }.asStateFlow()

    override suspend fun resolveFilePath(taskId: String, fileIndex: Int): String? =
        withContext(Dispatchers.IO) {
            val task = handles[taskId] ?: return@withContext null
            val handle = getValidHandle(taskId) ?: return@withContext null
            val info = handle.torrentFile() ?: return@withContext null
            val storage = info.files()
            if (fileIndex < 0 || fileIndex >= storage.numFiles()) return@withContext null
            File(task.saveDir, storage.filePath(fileIndex)).absolutePath
        }

    private fun ensureSessionStarted(): SessionManager = synchronized(sessionLock) {
        session?.takeIf { it.isRunning }?.let { return it }

        val settings = SettingsPack().apply {
            setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
        }
        val mgr = SessionManager()
        mgr.addListener(alertListener)
        mgr.start(SessionParams(settings))
        session = mgr
        startProgressPoller(mgr)
        mgr
    }

    private fun startProgressPoller(mgr: SessionManager) {
        scope.launch {
            while (isActive && mgr.isRunning) {
                for ((taskId, task) in handles) {
                    val handle = findHandle(mgr, task.infoHash) ?: continue
                    if (handle.isValid) {
                        publishSnapshot(taskId, handle)
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private val alertListener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.ADD_TORRENT.swig(),
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.PIECE_FINISHED.swig(),
            AlertType.TORRENT_FINISHED.swig(),
            AlertType.TORRENT_ERROR.swig()
        )

        override fun alert(alert: Alert<*>) {
            when (alert) {
                is AddTorrentAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                    handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                    publishSnapshot(taskId, handle)
                }

                is MetadataReceivedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                    val task = handles[taskId] ?: return@handleByInfoHash
                    val info = handle.torrentFile()
                    if (info != null && task.selectedFileIndices.isNotEmpty()) {
                        handle.prioritizeFiles(buildFilePriorities(info.numFiles(), task.selectedFileIndices))
                    }
                    handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                    applyStrictSequentialPriorities(handle, task.selectedFileIndices)
                    publishSnapshot(taskId, handle)
                }

                is PieceFinishedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                    val task = handles[taskId] ?: return@handleByInfoHash
                    applyStrictSequentialPriorities(handle, task.selectedFileIndices)
                    publishSnapshot(taskId, handle)
                }

                is TorrentFinishedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                    publishSnapshot(taskId, handle)
                }

                is TorrentErrorAlert -> handleByInfoHash(alert.handle()) { taskId, _ ->
                    states[taskId]?.let { flow ->
                        flow.value = flow.value.copy(
                            errorMessage = alert.error()?.message ?: "Torrent error",
                            downloadSpeedBytesPerSec = 0L
                        )
                    }
                }
            }
        }
    }

    private inline fun handleByInfoHash(
        handle: TorrentHandle,
        block: (taskId: String, handle: TorrentHandle) -> Unit
    ) {
        if (!handle.isValid) return
        val hex = handle.infoHash().toHex()
        val taskId = handles.entries.firstOrNull { it.value.infoHash.equals(hex, ignoreCase = true) }
            ?.key ?: return
        block(taskId, handle)
    }

    private fun publishSnapshot(taskId: String, handle: TorrentHandle) {
        val task = handles[taskId] ?: return
        val status = handle.status()
        val info = handle.torrentFile()
        val stateFlow = states.getOrPut(taskId) { MutableStateFlow(TorrentState(taskId = taskId)) }

        if (info == null) {
            stateFlow.value = stateFlow.value.copy(
                infoHash = task.infoHash,
                hasMetadata = false,
                downloadSpeedBytesPerSec = status.downloadPayloadRate().toLong(),
                peers = status.numPeers(),
                isPaused = status.flags().and_(TorrentFlags.PAUSED).non_zero()
            )
            return
        }

        val storage = info.files()
        val numFiles = storage.numFiles()
        val effectiveSelection = if (task.selectedFileIndices.isEmpty()) {
            (0 until numFiles).toSet()
        } else {
            task.selectedFileIndices
        }

        val fileRanges = (0 until numFiles).map { idx ->
            ContiguousByteTracker.TorrentFileRange(
                index = idx,
                torrentOffset = storage.fileOffset(idx),
                sizeBytes = storage.fileSize(idx)
            )
        }
        val tracker = ContiguousByteTracker(
            pieceLength = info.pieceLength().toLong(),
            totalTorrentSize = info.totalSize(),
            files = fileRanges
        )
        val pieces = status.pieces()
        val hasPiece: (Int) -> Boolean = { pieceIdx -> pieces.getBit(pieceIdx) }
        val contiguousPerFile = tracker.computeContiguousPerFile(hasPiece)
        val downloadedPerFile = tracker.computeDownloadedPerFile(hasPiece)

        val files = (0 until numFiles).map { idx ->
            TorrentFileInfo(
                index = idx,
                path = storage.filePath(idx),
                name = storage.fileName(idx),
                sizeBytes = storage.fileSize(idx),
                torrentOffset = storage.fileOffset(idx),
                contiguousBytes = contiguousPerFile[idx] ?: 0L,
                downloadedBytes = downloadedPerFile[idx] ?: 0L
            )
        }

        val selectedFiles = files.filter { it.index in effectiveSelection }
        val totalSelectedSize = selectedFiles.sumOf { it.sizeBytes }
        val totalSelectedDownloaded = selectedFiles.sumOf { it.downloadedBytes }
        val totalSelectedContiguous = selectedFiles.sumOf { it.contiguousBytes }

        stateFlow.value = stateFlow.value.copy(
            infoHash = task.infoHash,
            name = info.name(),
            hasMetadata = true,
            files = files,
            selectedFileIndices = effectiveSelection,
            totalSizeBytes = totalSelectedSize,
            downloadedBytes = totalSelectedDownloaded,
            contiguousBytes = totalSelectedContiguous,
            downloadSpeedBytesPerSec = status.downloadPayloadRate().toLong(),
            peers = status.numPeers(),
            isPaused = status.flags().and_(TorrentFlags.PAUSED).non_zero(),
            isFinished = status.isFinished || (totalSelectedSize > 0L && totalSelectedDownloaded >= totalSelectedSize),
            errorMessage = null
        )
    }

    private fun applyStrictSequentialPriorities(handle: TorrentHandle, selectedIndices: Set<Int>) {
        val info = handle.torrentFile() ?: return
        val status = handle.status()
        val pieces = status.pieces()
        val storage = info.files()
        val numFiles = storage.numFiles()
        val pieceLength = info.pieceLength().toLong()
        val totalSize = info.totalSize()
        if (pieceLength <= 0L || totalSize <= 0L) return

        val effectiveSelection = if (selectedIndices.isEmpty()) (0 until numFiles).toSet() else selectedIndices
        var deadlineMs = 0
        var assigned = 0

        for (fileIdx in effectiveSelection.sorted()) {
            if (fileIdx < 0 || fileIdx >= numFiles) continue
            val start = storage.fileOffset(fileIdx)
            val end = start + storage.fileSize(fileIdx)
            if (end <= start) continue
            val firstPiece = (start / pieceLength).toInt()
            val lastPiece = ((end - 1L) / pieceLength).toInt()
            for (piece in firstPiece..lastPiece) {
                if (!pieces.getBit(piece)) {
                    handle.setPieceDeadline(piece, deadlineMs)
                    deadlineMs += DEADLINE_STEP_MS
                    assigned++
                    if (assigned >= SEQUENTIAL_WINDOW_PIECES) return
                }
            }
        }
    }

    private fun buildFilePriorities(numFiles: Int, selected: Set<Int>): Array<Priority> =
        Array(numFiles) { idx ->
            if (selected.isEmpty() || idx in selected) Priority.DEFAULT else Priority.IGNORE
        }

    private fun getValidHandle(taskId: String): TorrentHandle? {
        val task = handles[taskId] ?: return null
        val mgr = session?.takeIf { it.isRunning } ?: return null
        return findHandle(mgr, task.infoHash)?.takeIf { it.isValid }
    }

    private fun findHandle(mgr: SessionManager, infoHashHex: String): TorrentHandle? = runCatching {
        mgr.find(Sha1Hash.parseHex(infoHashHex))
    }.getOrNull()

    private fun extractMagnetInfoHash(magnetUri: String): String? {
        val regex = Regex("xt=urn:btih:([A-Fa-f0-9]{40})")
        return regex.find(magnetUri)?.groupValues?.getOrNull(1)?.lowercase()
    }

    private companion object {
        const val TAG = "LibTorrentEngine"
        const val POLL_INTERVAL_MS = 1_000L
        const val DEADLINE_STEP_MS = 250
        const val SEQUENTIAL_WINDOW_PIECES = 16
    }
}
