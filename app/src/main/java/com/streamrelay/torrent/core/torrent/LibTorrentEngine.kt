package com.streamrelay.torrent.core.torrent

import com.streamrelay.torrent.core.logging.CrashLogger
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
class LibTorrentEngine(
    private val stateDir: File? = null
) : TorrentEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionLock = Any()
    private val snapshotLock = Any()
    private val sessionStateFile: File?
        get() = stateDir?.let { File(it.apply { mkdirs() }, "session.state") }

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

    /** Pre-warms the libtorrent session and DHT routing table before the user adds a magnet link. */
    fun warmUp() {
        scope.launch {
            runCatching { ensureSessionStarted() }
                .onFailure { CrashLogger.error(TAG, "Session warmUp failed", it) }
        }
    }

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
                val infoHashHex = info.infoHash().toHex().lowercase()
                val priorities = buildFilePriorities(info.numFiles(), request.selectedFileIndices)
                handles[request.taskId] = TaskHandle(
                    taskId = request.taskId,
                    infoHash = infoHashHex,
                    saveDir = saveDir,
                    selectedFileIndices = request.selectedFileIndices
                )
                CrashLogger.info(TAG, "Starting .torrent task=${request.taskId} hash=$infoHashHex")
                mgr.download(info, saveDir, null, priorities, null, TorrentFlags.SEQUENTIAL_DOWNLOAD)
                val handle = findHandle(mgr, infoHashHex)
                if (handle != null && handle.isValid) {
                    applyStrictSequentialPriorities(handle, request.selectedFileIndices)
                    publishSnapshot(request.taskId, handle)
                }
            } else {
                val magnetUri = request.sourceUri.trim()
                val hashHex = extractMagnetInfoHash(magnetUri) ?: run {
                    CrashLogger.error(TAG, "Invalid magnet URI for task=${request.taskId}")
                    stateFlow.value = stateFlow.value.copy(errorMessage = "Invalid magnet URI")
                    return@withContext
                }
                val existing = findHandle(mgr, hashHex)
                handles[request.taskId] = TaskHandle(
                    taskId = request.taskId,
                    infoHash = hashHex,
                    saveDir = saveDir,
                    selectedFileIndices = request.selectedFileIndices
                )
                if (existing != null && existing.isValid) {
                    CrashLogger.info(TAG, "Reusing existing magnet handle task=${request.taskId} hash=$hashHex")
                    existing.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                    existing.resume()
                    publishSnapshot(request.taskId, existing)
                } else {
                    CrashLogger.info(TAG, "Starting magnet task=${request.taskId} hash=$hashHex")
                    mgr.download(magnetUri, saveDir, TorrentFlags.SEQUENTIAL_DOWNLOAD)
                }
            }
        } catch (t: Throwable) {
            CrashLogger.error(TAG, "Failed to start torrent ${request.taskId}", t)
            stateFlow.value = stateFlow.value.copy(errorMessage = t.message ?: "Torrent start failed")
        }
    }

    override suspend fun pause(taskId: String) = withContext(Dispatchers.IO) {
        runCatching {
            val handle = getValidHandle(taskId) ?: return@withContext
            handle.pause()
            publishSnapshot(taskId, handle)
        }.onFailure { CrashLogger.error(TAG, "pause($taskId) failed", it) }
    }

    override suspend fun resume(taskId: String) = withContext(Dispatchers.IO) {
        runCatching {
            val handle = getValidHandle(taskId) ?: return@withContext
            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            handle.resume()
            publishSnapshot(taskId, handle)
        }.onFailure { CrashLogger.error(TAG, "resume($taskId) failed", it) }
    }

    override suspend fun cancel(taskId: String, deleteFiles: Boolean): Unit = withContext(Dispatchers.IO) {
        val task = handles.remove(taskId)
        val mgr = session
        runCatching {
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
        }.onFailure { CrashLogger.error(TAG, "cancel($taskId) failed", it) }
        CrashLogger.info(TAG, "Cancelled task=$taskId deleteFiles=$deleteFiles")
        states[taskId]?.let { flow ->
            flow.value = flow.value.copy(isCancelled = true, downloadSpeedBytesPerSec = 0L)
        }
    }

    override suspend fun selectFiles(taskId: String, indices: Set<Int>) = withContext(Dispatchers.IO) {
        val task = handles[taskId] ?: return@withContext
        task.selectedFileIndices = indices
        val handle = getValidHandle(taskId) ?: return@withContext
        val info = handle.torrentFile()?.takeIf { it.isValid } ?: return@withContext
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
            val info = handle.torrentFile()?.takeIf { it.isValid } ?: return@withContext null
            val storage = info.files()
            if (fileIndex < 0 || fileIndex >= storage.numFiles()) return@withContext null
            File(task.saveDir, storage.filePath(fileIndex)).absolutePath
        }

    private fun ensureSessionStarted(): SessionManager = synchronized(sessionLock) {
        session?.takeIf { it.isRunning }?.let { return it }

        val savedState = runCatching {
            sessionStateFile?.takeIf { it.exists() && it.length() > 0L }?.readBytes()
        }.getOrNull()

        val settings = SettingsPack().apply {
            setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
            setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
            setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
            setInteger(settings_pack.int_types.peer_connect_timeout.swigValue(), 10)
            setInteger(settings_pack.int_types.active_downloads.swigValue(), 4)
            setInteger(settings_pack.int_types.connections_limit.swigValue(), 200)
            setString(
                settings_pack.string_types.dht_bootstrap_nodes.swigValue(),
                DHT_BOOTSTRAP_NODES
            )
        }
        val params = if (savedState != null) {
            runCatching {
                SessionParams(savedState).also { it.setSettings(settings) }
            }.getOrElse {
                CrashLogger.error(TAG, "Ignoring corrupt session.state", it)
                SessionParams(settings)
            }
        } else {
            SessionParams(settings)
        }

        val mgr = SessionManager()
        mgr.addListener(alertListener)
        mgr.start(params)
        session = mgr
        CrashLogger.info(
            TAG,
            "libtorrent4j SessionManager started (restoredState=${savedState != null})"
        )
        startProgressPoller(mgr)
        mgr
    }

    private fun persistSessionState(mgr: SessionManager) {
        val file = sessionStateFile ?: return
        runCatching {
            val bytes = mgr.saveState()
            if (bytes != null && bytes.isNotEmpty()) {
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(file)
            }
        }.onFailure { CrashLogger.error(TAG, "Failed to persist session.state", it) }
    }

    private fun startProgressPoller(mgr: SessionManager) {
        scope.launch {
            var tick = 0
            while (isActive && mgr.isRunning) {
                for ((taskId, task) in handles) {
                    try {
                        val handle = findHandle(mgr, task.infoHash) ?: continue
                        if (handle.isValid) {
                            publishSnapshot(taskId, handle)
                        }
                    } catch (t: Throwable) {
                        CrashLogger.error(TAG, "Poller error for task=$taskId", t)
                    }
                }
                tick++
                if (tick % STATE_SAVE_INTERVAL_TICKS == 0) {
                    persistSessionState(mgr)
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
            try {
                when (alert) {
                    is AddTorrentAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        CrashLogger.info(TAG, "AddTorrentAlert task=$taskId")
                        handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                        runCatching {
                            handle.forceReannounce()
                            handle.forceDHTAnnounce()
                        }
                        publishSnapshot(taskId, handle)
                    }

                    is MetadataReceivedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        val task = handles[taskId] ?: return@handleByInfoHash
                        val info = handle.torrentFile()?.takeIf { it.isValid }
                        CrashLogger.info(
                            TAG,
                            "MetadataReceivedAlert task=$taskId files=${info?.numFiles() ?: 0} pieces=${info?.numPieces() ?: 0}"
                        )
                        if (info != null && task.selectedFileIndices.isNotEmpty()) {
                            handle.prioritizeFiles(
                                buildFilePriorities(info.numFiles(), task.selectedFileIndices)
                            )
                        }
                        handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                        applyStrictSequentialPriorities(handle, task.selectedFileIndices)
                        publishSnapshot(taskId, handle)
                        session?.takeIf { it.isRunning }?.let(::persistSessionState)
                    }

                    is PieceFinishedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        val task = handles[taskId] ?: return@handleByInfoHash
                        applyStrictSequentialPriorities(handle, task.selectedFileIndices)
                        publishSnapshot(taskId, handle)
                    }

                    is TorrentFinishedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        CrashLogger.info(TAG, "TorrentFinishedAlert task=$taskId")
                        publishSnapshot(taskId, handle)
                    }

                    is TorrentErrorAlert -> handleByInfoHash(alert.handle()) { taskId, _ ->
                        val msg = alert.error()?.message ?: "Torrent error"
                        CrashLogger.error(TAG, "TorrentErrorAlert task=$taskId: $msg")
                        states[taskId]?.let { flow ->
                            flow.value = flow.value.copy(
                                errorMessage = msg,
                                downloadSpeedBytesPerSec = 0L
                            )
                        }
                    }
                }
            } catch (t: Throwable) {
                CrashLogger.error(TAG, "Error handling alert ${alert.type()}", t)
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

    private fun publishSnapshot(taskId: String, handle: TorrentHandle): Unit = synchronized(snapshotLock) {
        val task = handles[taskId] ?: return
        if (!handle.isValid) return

        // QUERY_PIECES is required in libtorrent4j 2.x; without it status.pieces() is empty (size 0).
        val status = handle.status(TorrentHandle.QUERY_PIECES)
        val info = handle.torrentFile()?.takeIf { it.isValid }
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
        if (numFiles <= 0) return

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
        val pieceCount = pieces.size()
        val hasPiece: (Int) -> Boolean = { pieceIdx ->
            pieceIdx in 0 until pieceCount && pieces.getBit(pieceIdx)
        }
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

    private fun applyStrictSequentialPriorities(handle: TorrentHandle, selectedIndices: Set<Int>): Unit =
        synchronized(snapshotLock) {
            if (!handle.isValid) return
            val info = handle.torrentFile()?.takeIf { it.isValid } ?: return
            val status = handle.status(TorrentHandle.QUERY_PIECES)
            val pieces = status.pieces()
            val pieceCount = pieces.size()
            if (pieceCount <= 0) return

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
                val firstPiece = (start / pieceLength).toInt().coerceIn(0, pieceCount - 1)
                val lastPiece = ((end - 1L) / pieceLength).toInt().coerceIn(0, pieceCount - 1)
                for (piece in firstPiece..lastPiece) {
                    if (!pieces.getBit(piece)) {
                        handle.piecePriority(piece, Priority.TOP_PRIORITY)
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
        Regex("xt=urn:btih:([A-Fa-f0-9]{40})").find(magnetUri)?.groupValues?.getOrNull(1)?.let {
            return it.lowercase()
        }
        Regex("xt=urn:btih:([A-Za-z2-7]{32})").find(magnetUri)?.groupValues?.getOrNull(1)?.let {
            return base32ToHex(it)
        }
        return null
    }

    private fun base32ToHex(base32: String): String? = runCatching {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var buffer = 0
        var bitsLeft = 0
        val out = ByteArray(20)
        var outPos = 0
        for (ch in base32.uppercase()) {
            val value = alphabet.indexOf(ch)
            if (value < 0) return null
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                if (outPos < out.size) {
                    out[outPos++] = ((buffer shr bitsLeft) and 0xFF).toByte()
                }
            }
        }
        if (outPos != 20) return null
        out.joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private companion object {
        const val TAG = "LibTorrentEngine"
        const val POLL_INTERVAL_MS = 1_000L
        const val STATE_SAVE_INTERVAL_TICKS = 30
        const val DEADLINE_STEP_MS = 250
        const val SEQUENTIAL_WINDOW_PIECES = 16
        const val DHT_BOOTSTRAP_NODES =
            "router.bittorrent.com:6881,dht.transmissionbt.com:6881,router.utorrent.com:6881,dht.libtorrent.org:25401"
    }
}
