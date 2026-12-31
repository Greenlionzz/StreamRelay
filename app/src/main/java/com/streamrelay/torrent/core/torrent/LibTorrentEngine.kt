package com.streamrelay.torrent.core.torrent

import com.streamrelay.torrent.core.logging.CrashLogger
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.AddTorrentParams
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
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.ListenFailedAlert
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.PieceFinishedAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.bdecode_node
import org.libtorrent4j.swig.byte_vector
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.settings_pack
import org.libtorrent4j.swig.string_vector

/**
 * Android [TorrentEngine] backed by libtorrent4j `SessionManager`.
 *
 * Tuned to LibreTorrent parity for mobile Torrent-to-Telegram streaming:
 * - Dual-stack IPv4 + IPv6 listener on a randomized port (`37000..57000`) + IPv6 DHT bootstrap node.
 * - Preserves `.torrent` trackers & web seeds via libtorrent 2.x `load_torrent_parsed` and appends
 *   default public trackers to non-private torrents.
 * - Disables `AUTO_MANAGED` and `STOP_WHEN_READY` so libtorrent never silently queues/halts downloads.
 * - Enables protocol encryption (`pe_enabled` / `pe_both`), disables `enable_ip_notifier` & strict
 *   HTTPS tracker validation, and turns on slow-peer turnover (`4%`, `60s` inactivity timeout).
 * - Uses native `SEQUENTIAL_DOWNLOAD` with a gentle head boost (`Priority.SIX` on first 4 pieces)
 *   instead of a rigid sliding `TOP_PRIORITY` window that can deadlock on one slow peer.
 * - Leaves download-phase upload unlimited for fast tit-for-tat unchoking, then pauses immediately on
 *   `TorrentFinishedAlert` so finished books never seed in the background.
 * - Persists DHT session state & per-torrent fast-resume data and idles the poller when inactive.
 */
class LibTorrentEngine(
    private val stateDir: File? = null
) : TorrentEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionLock = Any()
    private val snapshotLock = Any()
    private val sessionStateFile: File?
        get() = stateDir?.let { File(it.apply { mkdirs() }, "session.state") }
    private val resumeDir: File?
        get() = stateDir?.let { File(it, "resume").apply { mkdirs() } }

    @Volatile
    private var session: SessionManager? = null

    @Volatile
    private var pollerJob: Job? = null

    private val handles = ConcurrentHashMap<String, TaskHandle>()
    private val states = ConcurrentHashMap<String, MutableStateFlow<TorrentState>>()

    private data class CachedMetadata(
        val name: String,
        val pieceLength: Long,
        val totalSize: Long,
        val numFiles: Int,
        val tracker: ContiguousByteTracker,
        val staticFiles: List<TorrentFileInfo>
    )

    private data class TaskHandle(
        val taskId: String,
        val infoHash: String,
        val saveDir: File,
        @Volatile var selectedFileIndices: Set<Int>,
        @Volatile var focusedFileIndices: Set<Int> = emptySet(),
        val releasedFilePaths: MutableSet<String> = ConcurrentHashMap.newKeySet(),
        @Volatile var metadata: CachedMetadata? = null,
        @Volatile var lastSnapshotMs: Long = 0L,
        @Volatile var lastPrioritizedPiece: Int = -1,
        @Volatile var lastDownloadedBytes: Long = 0L,
        @Volatile var lastProgressAtMs: Long = System.currentTimeMillis(),
        @Volatile var lastReannounceAtMs: Long = 0L,
        @Volatile var eofRetryCount: Int = 0,
        @Volatile var userPaused: Boolean = false
    )

    /** Pre-warms the libtorrent session and DHT routing table before the user adds a magnet link. */
    fun warmUp() {
        scope.launch {
            runCatching { ensureSessionStarted() }
                .onFailure { CrashLogger.error(TAG, "Session warmUp failed", it) }
        }
    }

    /**
     * Fetches the file list and sizes for a `.torrent` file or magnet link without downloading
     * file payload bytes, so the user can choose specific folders/subfolders beforehand.
     */
    suspend fun inspectTorrent(
        sourceUri: String,
        isTorrentFile: Boolean,
        tempDir: File,
        timeoutSeconds: Int = 25
    ): Result<List<TorrentFileInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = sourceUri.trim()
            if (cleaned.isBlank()) {
                error("Enter a magnet link or pick a .torrent file first.")
            }
            if (isTorrentFile) {
                val file = File(cleaned)
                if (!file.exists()) error("Torrent file not found.")
                val info = TorrentInfo(file)
                return@runCatching buildCachedMetadata(info).staticFiles
            }

            val hashHex = extractMagnetInfoHash(cleaned)
                ?: error("Invalid magnet link (missing infohash).")
            val mgr = ensureSessionStarted()

            // Reuse metadata immediately if this torrent is already in the session.
            val existing = findHandle(mgr, hashHex)
            val existingInfo = existing?.takeIf { it.isValid }?.torrentFile()?.takeIf { it.isValid }
            if (existingInfo != null) {
                return@runCatching buildCachedMetadata(existingInfo).staticFiles
            }

            val inspectDir = File(tempDir, "inspect_${hashHex.take(12)}_${System.currentTimeMillis()}").apply {
                mkdirs()
            }
            try {
                CrashLogger.info(TAG, "Inspecting magnet metadata hash=$hashHex timeout=${timeoutSeconds}s")
                val metadata = mgr.fetchMagnet(cleaned, timeoutSeconds.coerceIn(5, 60), inspectDir)
                    ?: error("Timed out fetching metadata. You can retry or start downloading directly.")
                if (metadata.isEmpty()) {
                    error("Received empty metadata for this magnet link.")
                }
                val info = TorrentInfo.bdecode(metadata)
                buildCachedMetadata(info).staticFiles
            } finally {
                runCatching { inspectDir.deleteRecursively() }
            }
        }.onFailure { err ->
            CrashLogger.error(TAG, "inspectTorrent failed", err)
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
        // Clear any stale paused/cancelled/error state before attaching or resuming so
        // TorrentUploadCoordinator never exits immediately on a stale snapshot.
        stateFlow.value = stateFlow.value.copy(
            isPaused = false,
            isCancelled = false,
            errorMessage = null
        )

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
                val existing = findHandle(mgr, infoHashHex)
                val priorities = buildFilePriorities(info.numFiles(), request.selectedFileIndices)
                handles[request.taskId] = TaskHandle(
                    taskId = request.taskId,
                    infoHash = infoHashHex,
                    saveDir = saveDir,
                    selectedFileIndices = request.selectedFileIndices
                )
                ensurePollerRunning(mgr)

                if (existing != null && existing.isValid) {
                    CrashLogger.info(TAG, "Reusing .torrent handle task=${request.taskId} hash=$infoHashHex")
                    runCatching { existing.swig().clear_error() }
                    configureActiveHandle(existing)
                    existing.resume()
                    applyHeadBoostPriorities(request.taskId, existing, force = true)
                    publishSnapshot(request.taskId, existing, force = true)
                } else if (tryRestoreFromResume(mgr, request.taskId, infoHashHex, saveDir, request.selectedFileIndices)) {
                    CrashLogger.info(TAG, "Restored .torrent from fast-resume task=${request.taskId} hash=$infoHashHex")
                } else {
                    CrashLogger.info(TAG, "Starting .torrent task=${request.taskId} hash=$infoHashHex")
                    val params = loadTorrentFileParams(torrentFile, saveDir, priorities)
                    addDefaultTrackers(params)
                    mgr.swig().async_add_torrent(params)
                    findHandle(mgr, infoHashHex)?.takeIf { it.isValid }?.let { handle ->
                        configureActiveHandle(handle)
                        applyHeadBoostPriorities(request.taskId, handle, force = true)
                        publishSnapshot(request.taskId, handle, force = true)
                    }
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
                ensurePollerRunning(mgr)

                if (existing != null && existing.isValid) {
                    CrashLogger.info(TAG, "Reusing existing magnet handle task=${request.taskId} hash=$hashHex")
                    runCatching { existing.swig().clear_error() }
                    configureActiveHandle(existing)
                    existing.resume()
                    publishSnapshot(request.taskId, existing, force = true)
                } else if (tryRestoreFromResume(mgr, request.taskId, hashHex, saveDir, request.selectedFileIndices)) {
                    CrashLogger.info(TAG, "Restored magnet from fast-resume task=${request.taskId} hash=$hashHex")
                } else {
                    CrashLogger.info(TAG, "Starting magnet task=${request.taskId} hash=$hashHex")
                    val ec = error_code()
                    val params = libtorrent.parse_magnet_uri(magnetUri, ec)
                    if (ec.value() != 0) {
                        error("Invalid magnet URI: ${ec.message()}")
                    }
                    params.setSave_path(saveDir.absolutePath)
                    params.setFlags(activeTorrentFlags(params.flags))
                    addDefaultTrackers(params)
                    mgr.swig().async_add_torrent(params)
                }
            }
        } catch (t: Throwable) {
            CrashLogger.error(TAG, "Failed to start torrent ${request.taskId}", t)
            stateFlow.value = stateFlow.value.copy(errorMessage = t.message ?: "Torrent start failed")
        }
    }

    /**
     * Uses libtorrent 2.x `load_torrent_parsed` so trackers, tracker tiers, and web seeds
     * are preserved on `add_torrent_params` instead of being dropped by `set_ti()`.
     */
    private fun loadTorrentFileParams(
        torrentFile: File,
        saveDir: File,
        priorities: Array<Priority>
    ): add_torrent_params {
        val bencode = torrentFile.readBytes()
        val vec = Vectors.bytes2byte_vector(bencode)
        val node = bdecode_node()
        val ec = error_code()
        val ret = bdecode_node.bdecode(vec, node, ec)
        if (ret != 0 || ec.value() != 0) {
            error("Invalid .torrent file: ${ec.message()}")
        }
        ec.clear()
        val params = add_torrent_params.load_torrent_parsed(node, ec)
        if (ec.value() != 0) {
            error("Failed loading .torrent file: ${ec.message()}")
        }
        params.setSave_path(saveDir.absolutePath)
        val prioVec = byte_vector()
        for (p in priorities) {
            prioVec.add(p.swig())
        }
        params.set_file_priorities(prioVec)
        params.setFlags(activeTorrentFlags(params.flags))
        return params
    }

    private fun tryRestoreFromResume(
        mgr: SessionManager,
        taskId: String,
        infoHashHex: String,
        saveDir: File,
        selectedFileIndices: Set<Int>
    ): Boolean {
        val resumeFile = resumeFileFor(infoHashHex)
        if (resumeFile == null || !resumeFile.exists() || resumeFile.length() == 0L) {
            CrashLogger.info(TAG, "No fast-resume file for task=$taskId hash=$infoHashHex")
            return false
        }
        return runCatching {
            val bytes = resumeFile.readBytes()
            val ec = error_code()
            val rawParams = libtorrent.read_resume_data_ex(Vectors.bytes2byte_vector(bytes), ec)
            if (ec.value() != 0) {
                CrashLogger.error(
                    TAG,
                    "Corrupt resume data for task=$taskId hash=$infoHashHex: ${ec.message()}, deleting"
                )
                resumeFile.delete()
                return false
            }
            rawParams.setSave_path(saveDir.absolutePath)
            rawParams.setFlags(activeTorrentFlags(rawParams.flags))
            val ti = rawParams.ti_ptr()
            if (ti != null && ti.is_valid && selectedFileIndices.isNotEmpty()) {
                val prioVec = byte_vector()
                for (p in buildFilePriorities(TorrentInfo(ti).numFiles(), selectedFileIndices)) {
                    prioVec.add(p.swig())
                }
                rawParams.set_file_priorities(prioVec)
            }
            addDefaultTrackers(rawParams)
            mgr.swig().async_add_torrent(rawParams)
            true
        }.onFailure {
            CrashLogger.error(TAG, "Fast-resume restore failed for task=$taskId hash=$infoHashHex", it)
            resumeFile.delete()
        }.getOrDefault(false)
    }

    override suspend fun pause(taskId: String) = withContext(Dispatchers.IO) {
        handles[taskId]?.userPaused = true
        runCatching {
            val handle = getValidHandle(taskId) ?: return@withContext
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.unsetFlags(TorrentFlags.STOP_WHEN_READY)
            if (handle.torrentFile()?.isValid == true) {
                handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
            }
            handle.pause()
            publishSnapshot(taskId, handle, force = true)
        }.onFailure { CrashLogger.error(TAG, "pause($taskId) failed", it) }
    }

    override suspend fun resume(taskId: String) = withContext(Dispatchers.IO) {
        handles[taskId]?.let {
            it.userPaused = false
            it.eofRetryCount = 0
        }
        states[taskId]?.let { flow ->
            flow.value = flow.value.copy(isPaused = false, errorMessage = null)
        }
        runCatching {
            val handle = getValidHandle(taskId) ?: return@withContext
            val mgr = session?.takeIf { it.isRunning }
            if (mgr != null) ensurePollerRunning(mgr)
            runCatching { handle.swig().clear_error() }
            configureActiveHandle(handle)
            handle.resume()
            applyHeadBoostPriorities(taskId, handle, force = true)
            publishSnapshot(taskId, handle, force = true)
        }.onFailure { CrashLogger.error(TAG, "resume($taskId) failed", it) }
    }

    override suspend fun cancel(taskId: String, deleteFiles: Boolean): Unit = withContext(Dispatchers.IO) {
        val task = handles.remove(taskId)
        val mgr = session
        runCatching {
            if (task != null) {
                if (deleteFiles) {
                    resumeFileFor(task.infoHash)?.delete()
                }
                if (mgr != null && mgr.isRunning) {
                    val handle = findHandle(mgr, task.infoHash)
                    if (handle != null && handle.isValid) {
                        if (deleteFiles) {
                            mgr.remove(handle, SessionHandle.DELETE_FILES)
                        } else {
                            mgr.remove(handle)
                        }
                    }
                }
            }
        }.onFailure { CrashLogger.error(TAG, "cancel($taskId) failed", it) }
        CrashLogger.info(TAG, "Cancelled task=$taskId deleteFiles=$deleteFiles")
        states[taskId]?.let { flow ->
            flow.value = flow.value.copy(isCancelled = true, downloadSpeedBytesPerSec = 0L)
        }
        if (deleteFiles) {
            states.remove(taskId)
        }
    }

    override suspend fun selectFiles(taskId: String, indices: Set<Int>) = withContext(Dispatchers.IO) {
        val task = handles[taskId] ?: return@withContext
        task.selectedFileIndices = indices
        val handle = getValidHandle(taskId) ?: return@withContext
        val info = handle.torrentFile()?.takeIf { it.isValid } ?: return@withContext
        handle.prioritizeFiles(buildFilePriorities(info.numFiles(), indices))
        applyHeadBoostPriorities(taskId, handle, force = true)
        publishSnapshot(taskId, handle, force = true)
    }

    override suspend fun focusFiles(taskId: String, activeFileIndices: Set<Int>) = withContext(Dispatchers.IO) {
        val task = handles[taskId] ?: return@withContext
        task.focusedFileIndices = activeFileIndices
        val handle = getValidHandle(taskId) ?: return@withContext
        val meta = task.metadata ?: return@withContext
        runCatching {
            val effective = if (activeFileIndices.isEmpty()) {
                task.selectedFileIndices.ifEmpty { (0 until meta.numFiles).toSet() }
            } else {
                activeFileIndices
            }
            handle.prioritizeFiles(buildFilePriorities(meta.numFiles, effective))
            applyHeadBoostPriorities(taskId, handle, force = true)
        }.onFailure { CrashLogger.error(TAG, "focusFiles($taskId) failed", it) }
    }

    override suspend fun releaseFile(taskId: String, fileIndex: Int, deleteFile: Boolean): Unit =
        withContext(Dispatchers.IO) {
            val task = handles[taskId] ?: return@withContext
            val handle = getValidHandle(taskId)
            if (handle != null && handle.isValid) {
                runCatching {
                    handle.filePriority(fileIndex, Priority.IGNORE)
                }.onFailure { CrashLogger.error(TAG, "filePriority IGNORE failed for $taskId/$fileIndex", it) }
            }
            val relPath = task.metadata?.staticFiles?.firstOrNull { it.index == fileIndex }?.path
            if (relPath != null) {
                task.releasedFilePaths += relPath
                task.releasedFilePaths += File(task.saveDir, relPath).absolutePath
            }
            if (deleteFile && relPath != null) {
                val target = File(task.saveDir, relPath)
                if (target.exists() && target.isFile) {
                    val freedBytes = target.length()
                    if (target.delete()) {
                        CrashLogger.info(
                            TAG,
                            "Released file index=$fileIndex (${freedBytes}B freed) task=$taskId"
                        )
                        // Clean up empty parent directories without removing task.saveDir itself.
                        var parent = target.parentFile
                        while (parent != null && parent != task.saveDir) {
                            val children = parent.listFiles()
                            if (children != null && children.isEmpty()) {
                                val next = parent.parentFile
                                parent.delete()
                                parent = next
                            } else {
                                break
                            }
                        }
                    }
                }
            }
        }

    override fun observeState(taskId: String): Flow<TorrentState> =
        states.getOrPut(taskId) { MutableStateFlow(TorrentState(taskId = taskId)) }.asStateFlow()

    override suspend fun resolveFilePath(taskId: String, fileIndex: Int): String? =
        withContext(Dispatchers.IO) {
            val task = handles[taskId] ?: return@withContext null
            val cached = task.metadata?.staticFiles?.firstOrNull { it.index == fileIndex }
            if (cached != null) {
                return@withContext File(task.saveDir, cached.path).absolutePath
            }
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

        val listenPort = pickRandomListenPort()
        val settings = SettingsPack().apply {
            // Dual-stack IPv4 + IPv6 listener (LibreTorrent parity) so peers on Jio/Airtel IPv6 connect directly.
            setString(settings_pack.string_types.listen_interfaces.swigValue(), "0.0.0.0:$listenPort,[::]:$listenPort")
            setInteger(settings_pack.int_types.max_retry_port_bind.swigValue(), PORT_RETRY_RANGE)

            // Fast peer & metadata discovery
            setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
            setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
            setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_outgoing_tcp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_incoming_tcp.swigValue(), true)
            setBoolean(settings_pack.bool_types.seeding_outgoing_connections.swigValue(), true)
            setBoolean(settings_pack.bool_types.prioritize_partial_pieces.swigValue(), false)
            setBoolean(settings_pack.bool_types.no_recheck_incomplete_resume.swigValue(), true)
            setBoolean(settings_pack.bool_types.rate_limit_ip_overhead.swigValue(), false)
            setBoolean(settings_pack.bool_types.enable_ip_notifier.swigValue(), false)
            setBoolean(settings_pack.bool_types.validate_https_trackers.swigValue(), false)

            // Protocol encryption (LibreTorrent default: enabled + both RC4/plaintext) to avoid ISP DPI throttling.
            setInteger(settings_pack.int_types.in_enc_policy.swigValue(), settings_pack.enc_policy.pe_enabled.swigValue())
            setInteger(settings_pack.int_types.out_enc_policy.swigValue(), settings_pack.enc_policy.pe_enabled.swigValue())
            setInteger(settings_pack.int_types.allowed_enc_level.swigValue(), settings_pack.enc_level.pe_both.swigValue())

            // LibreTorrent-grade peer turnover & timeouts so slow/dead peers rotate out quickly instead of halting.
            setInteger(settings_pack.int_types.tick_interval.swigValue(), 500)
            setInteger(settings_pack.int_types.connection_speed.swigValue(), 50)
            setInteger(settings_pack.int_types.peer_connect_timeout.swigValue(), 10)
            setInteger(settings_pack.int_types.handshake_timeout.swigValue(), 10)
            setInteger(settings_pack.int_types.peer_timeout.swigValue(), 120)
            setInteger(settings_pack.int_types.inactivity_timeout.swigValue(), 60)
            setInteger(settings_pack.int_types.request_timeout.swigValue(), 30)
            setInteger(settings_pack.int_types.utp_connect_timeout.swigValue(), 8_000)
            setInteger(settings_pack.int_types.utp_min_timeout.swigValue(), 1_000)
            setInteger(settings_pack.int_types.min_reconnect_time.swigValue(), 10)
            setInteger(settings_pack.int_types.max_failcount.swigValue(), 6)
            setInteger(settings_pack.int_types.peer_turnover.swigValue(), PEER_TURNOVER_PERCENT)
            setInteger(settings_pack.int_types.peer_turnover_cutoff.swigValue(), 90)
            setInteger(settings_pack.int_types.peer_turnover_interval.swigValue(), 300)
            setInteger(settings_pack.int_types.connections_limit.swigValue(), GLOBAL_CONNECTIONS_LIMIT)
            setInteger(settings_pack.int_types.max_peerlist_size.swigValue(), 2000)

            // Match LibreTorrent: unthrottled download-phase upload for fast tit-for-tat unchoking;
            // TorrentFinishedAlert still pauses immediately so we never seed finished books.
            setInteger(settings_pack.int_types.aio_threads.swigValue(), AIO_THREADS)
            setInteger(settings_pack.int_types.active_downloads.swigValue(), 4)
            setInteger(settings_pack.int_types.active_seeds.swigValue(), 4)
            setInteger(settings_pack.int_types.active_limit.swigValue(), 8)
            setInteger(settings_pack.int_types.upload_rate_limit.swigValue(), TORRENT_UPLOAD_CAP_BYTES_PER_SEC)
            setInteger(settings_pack.int_types.dht_upload_rate_limit.swigValue(), 32 * 1024)
            setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(), MAX_QUEUED_DISK_BYTES)
            setInteger(settings_pack.int_types.alert_queue_size.swigValue(), 5000)

            setString(
                settings_pack.string_types.dht_bootstrap_nodes.swigValue(),
                DHT_BOOTSTRAP_NODES
            )
            runCatching {
                setString(
                    settings_pack.string_types.peer_fingerprint.swigValue(),
                    libtorrent.generate_fingerprint(PEER_FINGERPRINT_PREFIX, 2, 13, 1, 0)
                )
                setString(settings_pack.string_types.user_agent.swigValue(), USER_AGENT)
            }
        }
        val params = (if (savedState != null) {
            runCatching {
                SessionParams(savedState).also { it.setSettings(settings) }
            }.getOrElse {
                CrashLogger.error(TAG, "Ignoring corrupt session.state", it)
                SessionParams(settings)
            }
        } else {
            SessionParams(settings)
        }).apply {
            runCatching { setDefaultDiskIO() }
        }

        val mgr = SessionManager()
        mgr.addListener(alertListener)
        mgr.start(params)
        session = mgr
        CrashLogger.info(
            TAG,
            "libtorrent4j SessionManager started (restoredState=${savedState != null})"
        )
        if (handles.isNotEmpty()) {
            ensurePollerRunning(mgr)
        }
        mgr
    }

    private fun ensurePollerRunning(mgr: SessionManager) {
        if (pollerJob?.isActive == true) return
        pollerJob = scope.launch {
            var tick = 0
            while (isActive && mgr.isRunning) {
                if (handles.isEmpty()) {
                    break
                }
                val now = System.currentTimeMillis()
                for ((taskId, task) in handles) {
                    try {
                        val handle = findHandle(mgr, task.infoHash) ?: continue
                        if (handle.isValid) {
                            publishSnapshot(taskId, handle, force = true)
                            val snap = states[taskId]?.value
                            if (snap != null && shouldReannounceStalled(
                                    userPaused = task.userPaused,
                                    isFinished = snap.isFinished,
                                    peers = snap.peers,
                                    downloadSpeedBytesPerSec = snap.downloadSpeedBytesPerSec,
                                    nowMs = now,
                                    lastProgressAtMs = task.lastProgressAtMs,
                                    lastReannounceAtMs = task.lastReannounceAtMs
                                )
                            ) {
                                task.lastReannounceAtMs = now
                                CrashLogger.info(
                                    TAG,
                                    "Stall watchdog re-announcing task=$taskId peers=${snap.peers} speed=${snap.downloadSpeedBytesPerSec}"
                                )
                                runCatching {
                                    handle.swig().clear_error()
                                    handle.resume()
                                    handle.forceReannounce()
                                    handle.forceDHTAnnounce()
                                }
                            }
                            if (tick > 0 && tick % RESUME_SAVE_INTERVAL_TICKS == 0 && handle.needSaveResumeData()) {
                                handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
                            }
                        }
                    } catch (t: Throwable) {
                        CrashLogger.error(TAG, "Poller error for task=$taskId", t)
                    }
                }
                tick++
                if (tick % STATE_SAVE_INTERVAL_TICKS == 0) {
                    persistSessionStateAsync(mgr)
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun persistSessionStateAsync(mgr: SessionManager) {
        val file = sessionStateFile ?: return
        scope.launch {
            runCatching {
                if (!mgr.isRunning) return@runCatching
                val bytes = mgr.saveState()
                if (bytes != null && bytes.isNotEmpty()) {
                    val tmp = File(file.parentFile, "${file.name}.tmp")
                    tmp.writeBytes(bytes)
                    tmp.renameTo(file)
                }
            }.onFailure { CrashLogger.error(TAG, "Failed to persist session.state", it) }
        }
    }

    private val alertListener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.ADD_TORRENT.swig(),
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.PIECE_FINISHED.swig(),
            AlertType.TORRENT_FINISHED.swig(),
            AlertType.TORRENT_ERROR.swig(),
            AlertType.SAVE_RESUME_DATA.swig(),
            AlertType.LISTEN_FAILED.swig()
        )

        override fun alert(alert: Alert<*>) {
            try {
                when (alert) {
                    is ListenFailedAlert -> {
                        CrashLogger.info(TAG, "ListenFailedAlert: ${alert.message()}")
                    }

                    is AddTorrentAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        val task = handles[taskId] ?: return@handleByInfoHash
                        val info = handle.torrentFile()?.takeIf { it.isValid }
                        val stateName = runCatching { handle.status().state().name }.getOrDefault("UNKNOWN")
                        CrashLogger.info(
                            TAG,
                            "AddTorrentAlert task=$taskId hasMetadata=${info != null} state=$stateName"
                        )
                        configureActiveHandle(handle)
                        if (info != null) {
                            // Fast-resume restored full metadata immediately!
                            task.metadata = buildCachedMetadata(info)
                            if (task.selectedFileIndices.isNotEmpty()) {
                                handle.prioritizeFiles(
                                    buildFilePriorities(info.numFiles(), task.selectedFileIndices)
                                )
                            }
                            if (task.userPaused) {
                                handle.pause()
                            } else {
                                handle.resume()
                                applyHeadBoostPriorities(taskId, handle, force = true)
                            }
                        } else {
                            runCatching {
                                handle.forceReannounce()
                                handle.forceDHTAnnounce()
                            }
                        }
                        publishSnapshot(taskId, handle, force = true)
                    }

                    is MetadataReceivedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        val task = handles[taskId] ?: return@handleByInfoHash
                        val info = handle.torrentFile()?.takeIf { it.isValid }
                        CrashLogger.info(
                            TAG,
                            "MetadataReceivedAlert task=$taskId files=${info?.numFiles() ?: 0} pieces=${info?.numPieces() ?: 0}"
                        )
                        if (info != null) {
                            task.metadata = buildCachedMetadata(info)
                            if (task.selectedFileIndices.isNotEmpty()) {
                                handle.prioritizeFiles(
                                    buildFilePriorities(info.numFiles(), task.selectedFileIndices)
                                )
                            }
                        }
                        configureActiveHandle(handle)
                        applyHeadBoostPriorities(taskId, handle, force = true)
                        publishSnapshot(taskId, handle, force = true)
                        session?.takeIf { it.isRunning }?.let(::persistSessionStateAsync)
                        runCatching { handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT) }
                    }

                    is PieceFinishedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        publishSnapshot(taskId, handle, force = false)
                    }

                    is TorrentFinishedAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        CrashLogger.info(TAG, "TorrentFinishedAlert task=$taskId — pausing to save battery & uplink")
                        publishSnapshot(taskId, handle, force = true)
                        runCatching {
                            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                            handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
                            handle.pause()
                        }
                    }

                    is SaveResumeDataAlert -> {
                        val h = alert.handle()
                        if (!h.isValid) return
                        val hex = h.infoHash().toHex().lowercase()
                        // Serialize synchronously on the alert thread: alert.params() wraps native
                        // C++ memory owned by the alert and becomes invalid once alert() returns.
                        val data = runCatching {
                            AddTorrentParams.writeResumeDataBuf(alert.params())
                        }.onFailure {
                            CrashLogger.error(TAG, "Failed serializing resume data for $hex", it)
                        }.getOrNull() ?: return
                        scope.launch {
                            runCatching {
                                val out = resumeFileFor(hex) ?: return@runCatching
                                val tmp = File(out.parentFile, "${out.name}.tmp")
                                tmp.writeBytes(data)
                                tmp.renameTo(out)
                            }.onFailure { CrashLogger.error(TAG, "Failed writing resume data for $hex", it) }
                        }
                    }

                    is TorrentErrorAlert -> handleByInfoHash(alert.handle()) { taskId, handle ->
                        val task = handles[taskId]
                        val err = alert.error()
                        val msg = err?.message ?: "Torrent error"
                        val code = err?.value ?: 0
                        val filename = runCatching { alert.filename() }.getOrNull().orEmpty()
                        val isFinished = runCatching { handle.status().isFinished }.getOrDefault(false)
                        val action = classifyTorrentError(
                            errorMessage = msg,
                            filename = filename,
                            releasedFilePaths = task?.releasedFilePaths.orEmpty(),
                            isFinished = isFinished,
                            eofRetryCount = task?.eofRetryCount ?: 0
                        )
                        when (action) {
                            TorrentErrorAction.IGNORE_RELEASED -> {
                                CrashLogger.info(
                                    TAG,
                                    "Ignoring TorrentErrorAlert for finished/released file task=$taskId code=$code msg=$msg file=$filename"
                                )
                                runCatching {
                                    handle.swig().clear_error()
                                    if (task?.userPaused != true && !isFinished) {
                                        handle.resume()
                                    }
                                }
                            }

                            TorrentErrorAction.RECOVER_TRANSIENT_EOF -> {
                                val attempt = (task?.eofRetryCount ?: 0) + 1
                                task?.eofRetryCount = attempt
                                CrashLogger.info(
                                    TAG,
                                    "Auto-recovering transient EOF ($attempt/$MAX_EOF_RETRIES) task=$taskId code=$code msg=$msg file=$filename"
                                )
                                runCatching {
                                    handle.swig().clear_error()
                                    if (task?.userPaused != true) {
                                        handle.resume()
                                    }
                                }
                            }

                            TorrentErrorAction.FATAL -> {
                                CrashLogger.error(
                                    TAG,
                                    "TorrentErrorAlert task=$taskId code=$code msg=$msg file=$filename"
                                )
                                states[taskId]?.let { flow ->
                                    flow.value = flow.value.copy(
                                        errorMessage = msg,
                                        downloadSpeedBytesPerSec = 0L
                                    )
                                }
                            }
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

    private fun buildCachedMetadata(info: TorrentInfo): CachedMetadata {
        val storage = info.files()
        val numFiles = storage.numFiles()
        val ranges = ArrayList<ContiguousByteTracker.TorrentFileRange>(numFiles)
        val staticFiles = ArrayList<TorrentFileInfo>(numFiles)
        for (idx in 0 until numFiles) {
            val offset = storage.fileOffset(idx)
            val size = storage.fileSize(idx)
            ranges += ContiguousByteTracker.TorrentFileRange(idx, offset, size)
            staticFiles += TorrentFileInfo(
                index = idx,
                path = storage.filePath(idx),
                name = storage.fileName(idx),
                sizeBytes = size,
                torrentOffset = offset
            )
        }
        val pieceLength = info.pieceLength().toLong()
        val totalSize = info.totalSize()
        return CachedMetadata(
            name = info.name(),
            pieceLength = pieceLength,
            totalSize = totalSize,
            numFiles = numFiles,
            tracker = ContiguousByteTracker(pieceLength, totalSize, ranges),
            staticFiles = staticFiles
        )
    }

    private fun publishSnapshot(
        taskId: String,
        handle: TorrentHandle,
        force: Boolean
    ): Unit = synchronized(snapshotLock) {
        val task = handles[taskId] ?: return
        if (!handle.isValid) return

        val now = System.currentTimeMillis()
        if (!force && now - task.lastSnapshotMs < MIN_SNAPSHOT_INTERVAL_MS) {
            return
        }
        task.lastSnapshotMs = now

        val stateFlow = states.getOrPut(taskId) { MutableStateFlow(TorrentState(taskId = taskId)) }
        var meta = task.metadata
        if (meta == null) {
            val info = handle.torrentFile()?.takeIf { it.isValid }
            if (info == null) {
                val status = handle.status()
                stateFlow.value = stateFlow.value.copy(
                    infoHash = task.infoHash,
                    hasMetadata = false,
                    downloadSpeedBytesPerSec = status.downloadPayloadRate().toLong(),
                    peers = status.numPeers(),
                    isPaused = task.userPaused
                )
                return
            }
            meta = buildCachedMetadata(info)
            task.metadata = meta
        }

        if (meta.numFiles <= 0) return

        val status = handle.status(TorrentHandle.QUERY_PIECES)
        val effectiveSelection = if (task.selectedFileIndices.isEmpty()) {
            (0 until meta.numFiles).toSet()
        } else {
            task.selectedFileIndices
        }

        val pieces = status.pieces()
        val pieceCount = pieces.size()
        val hasPiece: (Int) -> Boolean = { pieceIdx ->
            pieceIdx in 0 until pieceCount && pieces.getBit(pieceIdx)
        }
        val contiguousPerFile = meta.tracker.computeContiguousPerFile(hasPiece)
        val downloadedPerFile = meta.tracker.computeDownloadedPerFile(hasPiece)

        val files = meta.staticFiles.map { base ->
            base.copy(
                contiguousBytes = contiguousPerFile[base.index] ?: 0L,
                downloadedBytes = downloadedPerFile[base.index] ?: 0L
            )
        }

        val selectedFiles = files.filter { it.index in effectiveSelection }
        val totalSelectedSize = selectedFiles.sumOf { it.sizeBytes }
        val totalSelectedDownloaded = selectedFiles.sumOf { it.downloadedBytes }
        val totalSelectedContiguous = selectedFiles.sumOf { it.contiguousBytes }

        val dlRate = status.downloadPayloadRate().toLong()
        if (totalSelectedDownloaded > task.lastDownloadedBytes) {
            task.lastDownloadedBytes = totalSelectedDownloaded
            task.lastProgressAtMs = now
            task.eofRetryCount = 0
        } else if (dlRate > 0L) {
            task.lastProgressAtMs = now
        }

        stateFlow.value = stateFlow.value.copy(
            infoHash = task.infoHash,
            name = meta.name,
            hasMetadata = true,
            files = files,
            selectedFileIndices = effectiveSelection,
            totalSizeBytes = totalSelectedSize,
            downloadedBytes = totalSelectedDownloaded,
            contiguousBytes = totalSelectedContiguous,
            pieceLength = meta.pieceLength,
            downloadSpeedBytesPerSec = dlRate,
            peers = status.numPeers(),
            // Never report TorrentFinishedAlert's seeding auto-pause or async resume lag as paused.
            isPaused = task.userPaused,
            isFinished = status.isFinished || (totalSelectedSize > 0L && totalSelectedDownloaded >= totalSelectedSize)
        )
    }

    /**
     * Gives the leading pieces of the active file a gentle priority boost (`Priority.SIX`)
     * so Telegram's 5% threshold fills quickly, while letting libtorrent's native
     * `SEQUENTIAL_DOWNLOAD` freely skip slow/unavailable head pieces instead of halting the swarm.
     */
    private fun applyHeadBoostPriorities(
        taskId: String,
        handle: TorrentHandle,
        force: Boolean
    ): Unit = synchronized(snapshotLock) {
        val task = handles[taskId] ?: return
        if (!handle.isValid) return
        val meta = task.metadata ?: return
        if (meta.pieceLength <= 0L || meta.totalSize <= 0L) return

        val status = handle.status(TorrentHandle.QUERY_PIECES)
        val pieces = status.pieces()
        val pieceCount = pieces.size()
        if (pieceCount <= 0) return

        val effectiveSelection = if (task.focusedFileIndices.isNotEmpty()) {
            task.focusedFileIndices
        } else if (task.selectedFileIndices.isNotEmpty()) {
            task.selectedFileIndices
        } else {
            (0 until meta.numFiles).toSet()
        }

        val firstFile = meta.staticFiles.firstOrNull {
            it.index in effectiveSelection && it.sizeBytes > 0L
        } ?: return
        val firstPiece = (firstFile.torrentOffset / meta.pieceLength).toInt().coerceIn(0, pieceCount - 1)
        val lastPiece = ((firstFile.torrentOffset + firstFile.sizeBytes - 1L) / meta.pieceLength)
            .toInt().coerceIn(0, pieceCount - 1)
        if (!force && firstPiece == task.lastPrioritizedPiece) return
        task.lastPrioritizedPiece = firstPiece

        var boosted = 0
        for (piece in firstPiece..lastPiece) {
            if (!pieces.getBit(piece)) {
                handle.piecePriority(piece, Priority.SIX)
                boosted++
                if (boosted >= HEAD_BOOST_PIECES) return
            }
        }
    }

    private fun activeTorrentFlags(existing: org.libtorrent4j.swig.torrent_flags_t): org.libtorrent4j.swig.torrent_flags_t =
        existing
            .and_(TorrentFlags.AUTO_MANAGED.inv())
            .and_(TorrentFlags.PAUSED.inv())
            .and_(TorrentFlags.STOP_WHEN_READY.inv())
            .or_(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            .or_(TorrentFlags.NEED_SAVE_RESUME)

    private fun configureActiveHandle(handle: TorrentHandle) {
        if (!handle.isValid) return
        runCatching {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.unsetFlags(TorrentFlags.STOP_WHEN_READY)
            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            handle.swig().set_max_connections(CONNECTIONS_LIMIT_PER_TORRENT)
            handle.swig().set_max_uploads(UPLOADS_LIMIT_PER_TORRENT)
        }
    }

    private fun addDefaultTrackers(params: add_torrent_params) {
        val ti = params.ti_ptr()
        if (ti != null && ti.is_valid && ti.priv()) return
        val existing = params.trackers ?: string_vector()
        val existingLower = HashSet<String>()
        for (i in 0 until existing.size) {
            existingLower += existing[i].lowercase()
        }
        var added = 0
        for (tr in DEFAULT_PUBLIC_TRACKERS) {
            if (existingLower.add(tr.lowercase())) {
                existing.add(tr)
                added++
            }
        }
        if (added > 0) {
            params.setTrackers(existing)
        }
    }

    private fun buildFilePriorities(numFiles: Int, selected: Set<Int>): Array<Priority> =
        Array(numFiles) { idx ->
            if (selected.isEmpty() || idx in selected) Priority.DEFAULT else Priority.IGNORE
        }

    private fun resumeFileFor(infoHashHex: String): File? =
        resumeDir?.let { File(it, "${infoHashHex.lowercase()}.resume") }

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

    internal enum class TorrentErrorAction {
        IGNORE_RELEASED,
        RECOVER_TRANSIENT_EOF,
        FATAL
    }

    internal companion object {
        const val TAG = "LibTorrentEngine"
        const val POLL_INTERVAL_MS = 1_000L
        const val MIN_SNAPSHOT_INTERVAL_MS = 250L
        const val STATE_SAVE_INTERVAL_TICKS = 30
        const val RESUME_SAVE_INTERVAL_TICKS = 20
        const val HEAD_BOOST_PIECES = 4
        const val MAX_EOF_RETRIES = 3
        const val ZERO_PEER_REANNOUNCE_MS = 20_000L
        const val STALL_REANNOUNCE_MS = 45_000L
        const val REANNOUNCE_COOLDOWN_MS = 30_000L
        const val TORRENT_UPLOAD_CAP_BYTES_PER_SEC = 0 // Unlimited while downloading (LibreTorrent parity); pauses on finish
        const val GLOBAL_CONNECTIONS_LIMIT = 200
        const val CONNECTIONS_LIMIT_PER_TORRENT = 60
        const val UPLOADS_LIMIT_PER_TORRENT = 6
        const val PEER_TURNOVER_PERCENT = 4
        const val AIO_THREADS = 4
        const val MAX_QUEUED_DISK_BYTES = 8 * 1024 * 1024
        const val PORT_RANGE_FIRST = 37_000
        const val PORT_RANGE_LAST = 57_000
        const val PORT_RETRY_RANGE = 10
        const val PEER_FINGERPRINT_PREFIX = "Sr"
        const val USER_AGENT = "StreamRelay/2.13.1"
        const val DHT_BOOTSTRAP_NODES =
            "router.bittorrent.com:6881,dht.transmissionbt.com:6881,router.utorrent.com:6881,dht.libtorrent.org:25401,outer.silotis.us:6881"

        val DEFAULT_PUBLIC_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://open.demonii.com:1337/announce",
            "udp://explodie.org:6969/announce",
            "udp://tracker.openbittorrent.com:6969/announce",
            "udp://exodus.desync.com:6969/announce"
        )

        internal fun pickRandomListenPort(random: Random = Random.Default): Int =
            PORT_RANGE_FIRST + random.nextInt(PORT_RANGE_LAST - PORT_RETRY_RANGE - PORT_RANGE_FIRST)

        internal fun shouldReannounceStalled(
            userPaused: Boolean,
            isFinished: Boolean,
            peers: Int,
            downloadSpeedBytesPerSec: Long,
            nowMs: Long,
            lastProgressAtMs: Long,
            lastReannounceAtMs: Long
        ): Boolean {
            if (userPaused || isFinished) return false
            if (downloadSpeedBytesPerSec > 0L) return false
            if (lastReannounceAtMs > 0L && nowMs - lastReannounceAtMs < REANNOUNCE_COOLDOWN_MS) return false
            val idleMs = nowMs - lastProgressAtMs
            return (peers == 0 && idleMs >= ZERO_PEER_REANNOUNCE_MS) || idleMs >= STALL_REANNOUNCE_MS
        }

        internal fun classifyTorrentError(
            errorMessage: String,
            filename: String,
            releasedFilePaths: Set<String>,
            isFinished: Boolean,
            eofRetryCount: Int,
            maxEofRetries: Int = MAX_EOF_RETRIES
        ): TorrentErrorAction {
            if (isFinished) return TorrentErrorAction.IGNORE_RELEASED
            if (filename.isNotBlank() && releasedFilePaths.any { released ->
                    filename == released || filename.endsWith("/$released")
                }
            ) {
                return TorrentErrorAction.IGNORE_RELEASED
            }
            val normalized = errorMessage.trim().lowercase()
            val isEof = normalized == "end of file" ||
                normalized == "eof" ||
                normalized.contains("end of file")
            if (isEof && eofRetryCount < maxEofRetries) {
                return TorrentErrorAction.RECOVER_TRANSIENT_EOF
            }
            return TorrentErrorAction.FATAL
        }
    }
}
