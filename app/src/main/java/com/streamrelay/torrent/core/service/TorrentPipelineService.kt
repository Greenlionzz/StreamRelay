package com.streamrelay.torrent.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.streamrelay.torrent.core.discover.BookCoverLookup
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.pipeline.PipelineProgress
import com.streamrelay.torrent.core.pipeline.TorrentUploadCoordinator
import com.streamrelay.torrent.core.player.ChannelLibrarySync
import com.streamrelay.torrent.core.sync.GistSyncManager
import com.streamrelay.torrent.core.torrent.TorrentPipelineStatus
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.TorrentTaskDao
import com.streamrelay.torrent.ui.ByteFormat
import com.streamrelay.torrent.ui.MainActivity
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Foreground `dataSync` service running [TorrentUploadCoordinator] with dual-progress notification
 * (Torrent Download %/speed + Telegram Upload %/speed), WakeLock + WifiLock for screen-off
 * stability, and race-free Pause/Resume/Cancel actions.
 */
class TorrentPipelineService : LifecycleService() {

    private val coordinator: TorrentUploadCoordinator by inject()
    private val torrentTaskDao: TorrentTaskDao by inject()
    private val channelLibrarySync: ChannelLibrarySync by inject()
    private val audiobookDao: AudiobookDao by inject()
    private val appPreferences: AppPreferences by inject()
    private val bookCoverLookup: BookCoverLookup by inject()
    private val gistSyncManager: GistSyncManager by inject()

    // Dedicated scope so stopSelf() / onDestroy() never cancels an in-flight pause() or cancel().
    private val controlScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pendingControlOps = AtomicInteger(0)
    private var notificationJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val notificationManager: NotificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val taskId = intent?.getStringExtra(EXTRA_TASK_ID)

        when (intent?.action) {
            ACTION_START, ACTION_RESUME -> if (taskId != null) startTask(taskId)

            ACTION_PAUSE -> if (taskId != null) handlePause(taskId)

            ACTION_CANCEL -> if (taskId != null) {
                val deleteFiles = intent.getBooleanExtra(EXTRA_DELETE_FILES, true)
                handleCancel(taskId, deleteFiles)
            }
        }
        return START_NOT_STICKY
    }

    private fun handlePause(taskId: String) {
        pendingControlOps.incrementAndGet()
        val runningJob = activeJobs.remove(taskId)
        runningJob?.cancel()
        CrashLogger.info(TAG, "ACTION_PAUSE task=$taskId hadActiveJob=${runningJob != null}")

        controlScope.launch {
            try {
                // Even if activeJobs was already empty (stale UI state), ensure non-terminal tasks pause cleanly.
                val stored = torrentTaskDao.byId(taskId)
                val status = stored?.let { TorrentPipelineStatus.fromStored(it.status) }
                if (runningJob != null || (status != null && !status.isTerminal && status != TorrentPipelineStatus.PAUSED)) {
                    coordinator.pause(taskId)
                    CrashLogger.info(TAG, "Paused task=$taskId")
                } else {
                    CrashLogger.info(TAG, "Task=$taskId already ${status?.name ?: "missing"}")
                }
            } catch (t: Throwable) {
                CrashLogger.error(TAG, "Pause failed for task=$taskId", t)
            } finally {
                pendingControlOps.decrementAndGet()
                stopIfIdle()
            }
        }
    }

    private fun handleCancel(taskId: String, deleteFiles: Boolean) {
        pendingControlOps.incrementAndGet()
        activeJobs.remove(taskId)?.cancel()
        CrashLogger.info(TAG, "ACTION_CANCEL task=$taskId deleteFiles=$deleteFiles")

        controlScope.launch {
            try {
                coordinator.cancel(taskId, deleteFiles)
            } catch (t: Throwable) {
                CrashLogger.error(TAG, "Cancel failed for task=$taskId", t)
            } finally {
                pendingControlOps.decrementAndGet()
                stopIfIdle()
            }
        }
    }

    override fun onDestroy() {
        notificationJob?.cancel()
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        releaseLocks()
        notificationManager.cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    private fun startTask(taskId: String) {
        if (activeJobs[taskId]?.isActive == true) {
            CrashLogger.info(TAG, "Ignoring duplicate startTask for active task=$taskId")
            return
        }
        acquireLocks()
        startForegroundCompat(
            buildNotification(
                PipelineProgress(
                    taskId = taskId,
                    status = TorrentPipelineStatus.FETCHING_METADATA,
                    name = "StreamRelay"
                )
            )
        )
        startNotificationUpdater()

        val enrichJob = controlScope.launch {
            runCatching {
                val resolvedName = coordinator.progress.first { map ->
                    val entry = map[taskId] ?: return@first false
                    entry.status.isTerminal || (
                        entry.status != TorrentPipelineStatus.FETCHING_METADATA &&
                            entry.name.isNotBlank() &&
                            !PLACEHOLDER_TORRENT_NAMES.contains(entry.name)
                        )
                }[taskId]?.name
                if (!resolvedName.isNullOrBlank() && !PLACEHOLDER_TORRENT_NAMES.contains(resolvedName)) {
                    enrichBookCoverIfMissing(taskId, resolvedName)
                }
            }.onFailure { CrashLogger.error(TAG, "Background cover lookup failed for $taskId", it) }
        }

        val job = lifecycleScope.launch(Dispatchers.IO) {
            var finalStatus = TorrentPipelineStatus.CANCELLED
            var finalName = "StreamRelay"
            try {
                finalStatus = coordinator.run(taskId)
                finalName = coordinator.progress.value[taskId]?.name?.ifBlank { "StreamRelay" }
                    ?: "StreamRelay"
            } finally {
                enrichJob.cancel()
                activeJobs.remove(taskId)
                if (finalStatus == TorrentPipelineStatus.COMPLETED) {
                    postFinishedNotification(taskId, finalName, "Upload completed")
                    val chatId = runCatching { torrentTaskDao.byId(taskId)?.targetChatId }.getOrNull()
                    if (chatId != null) {
                        controlScope.launch {
                            runCatching {
                                channelLibrarySync.syncChannel(chatId, maxMessages = 100)
                                if (finalName.isNotBlank() && !PLACEHOLDER_TORRENT_NAMES.contains(finalName)) {
                                    enrichBookCoverIfMissing(taskId, finalName)
                                }
                                gistSyncManager.scheduleAutoSync(delayMs = 1_000L)
                            }.onFailure { CrashLogger.error(TAG, "Auto-sync after upload failed", it) }
                        }
                    }
                } else if (finalStatus == TorrentPipelineStatus.FAILED) {
                    val err = coordinator.progress.value[taskId]?.errorMessage ?: "Upload failed"
                    postFinishedNotification(taskId, finalName, err)
                }
                stopIfIdle()
            }
        }
        activeJobs[taskId] = job
    }

    private suspend fun enrichBookCoverIfMissing(taskId: String, torrentName: String) {
        val existing = audiobookDao.byId("task:$taskId") ?: audiobookDao.byTaskId(taskId)
        if (!existing?.coverUrl.isNullOrBlank()) return

        val country = runCatching { appPreferences.prefs.first().discoverCountry }.getOrDefault("us")
        val match = bookCoverLookup.lookup(rawQuery = torrentName, country = country)
            .matches.firstOrNull() ?: return
        val coverUrl = match.coverUrl?.takeIf { it.isNotBlank() } ?: return

        val task = torrentTaskDao.byId(taskId)
        if (existing != null) {
            val shouldUpdateTitle = existing.title.isBlank() ||
                PLACEHOLDER_TORRENT_NAMES.contains(existing.title)
            audiobookDao.enrichMetadataIfMissing(
                id = existing.id,
                title = if (shouldUpdateTitle) match.title else "",
                author = match.author,
                coverUrl = coverUrl,
                summary = match.summary,
                genre = match.genre
            )
        } else if (task != null) {
            audiobookDao.insertIfAbsent(
                AudiobookEntity(
                    id = "task:$taskId",
                    title = match.title.ifBlank { torrentName },
                    author = match.author,
                    coverUrl = coverUrl,
                    summary = match.summary,
                    genre = match.genre,
                    shelf = AudiobookEntity.SHELF_WANT_TO_READ,
                    sourceChatId = task.targetChatId,
                    taskId = taskId,
                    infoHash = task.infoHash,
                    addedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "StreamRelay::PipelineWakeLock"
                ).apply { setReferenceCounted(false) }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(MAX_WAKELOCK_MS)
                CrashLogger.info(TAG, "Acquired PARTIAL_WAKE_LOCK")
            }

            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "StreamRelay::PipelineWifiLock")
                    .apply { setReferenceCounted(false) }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
                CrashLogger.info(TAG, "Acquired WifiLock")
            }
        } catch (t: Throwable) {
            CrashLogger.error(TAG, "Failed to acquire wake/wifi locks", t)
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                CrashLogger.info(TAG, "Released PARTIAL_WAKE_LOCK")
            }
        }
        runCatching {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
                CrashLogger.info(TAG, "Released WifiLock")
            }
        }
    }

    private fun startNotificationUpdater() {
        if (notificationJob?.isActive == true) return
        notificationJob = lifecycleScope.launch {
            while (isActive) {
                if (activeJobs.isEmpty()) break
                val snapshot = coordinator.progress.value
                val current = activeJobs.keys.firstNotNullOfOrNull { snapshot[it] }
                    ?: snapshot.values.firstOrNull { !it.status.isTerminal }
                if (current != null) {
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(current))
                }
                delay(1_000L)
            }
        }
    }

    private fun stopIfIdle() {
        mainHandler.post {
            if (activeJobs.isEmpty() && pendingControlOps.get() == 0) {
                notificationJob?.cancel()
                notificationJob = null
                releaseLocks()
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                runCatching { notificationManager.cancel(NOTIFICATION_ID) }
                stopSelf()
            }
        }
    }

    private fun postFinishedNotification(taskId: String, title: String, message: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        notificationManager.notify(DONE_NOTIFICATION_BASE_ID + (taskId.hashCode() and 0x7FFF), notification)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(progress: PipelineProgress): Notification {
        val title = progress.name.ifBlank { "StreamRelay" }
        val dlSpeed = if (progress.downloadSpeedBytesPerSec > 0) {
            " (${ByteFormat.speed(progress.downloadSpeedBytesPerSec)})"
        } else {
            ""
        }
        val ulSpeed = if (progress.uploadSpeedBytesPerSec > 0) {
            " (${ByteFormat.speed(progress.uploadSpeedBytesPerSec)})"
        } else {
            ""
        }
        val statusLabel = if (progress.status == TorrentPipelineStatus.BUFFERING) {
            "Buffering to ${progress.thresholdPercent}%"
        } else {
            progress.status.label
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText("DL ${progress.downloadPercent}%$dlSpeed · UL ${progress.uploadPercent}%$ulSpeed")
            .setSubText(statusLabel)
            .setContentIntent(openAppIntent())
            .setOngoing(!progress.status.isTerminal)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, progress.uploadPercent, progress.status == TorrentPipelineStatus.FETCHING_METADATA)

        if (!progress.status.isTerminal) {
            if (progress.status == TorrentPipelineStatus.PAUSED) {
                builder.addAction(0, "Resume", pendingIntent(ACTION_RESUME, progress.taskId, REQ_PAUSE_RESUME))
            } else {
                builder.addAction(0, "Pause", pendingIntent(ACTION_PAUSE, progress.taskId, REQ_PAUSE_RESUME))
            }
            builder.addAction(0, "Cancel", pendingIntent(ACTION_CANCEL, progress.taskId, REQ_CANCEL))
        }
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun pendingIntent(action: String, taskId: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, TorrentPipelineService::class.java).apply {
            this.action = action
            putExtra(EXTRA_TASK_ID, taskId)
        }
        val code = requestCode + (taskId.hashCode() and 0x0FFF)
        return PendingIntent.getService(
            this,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Torrent Streaming",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Live download and Telegram upload progress"
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "TorrentPipelineService"
        private const val MAX_WAKELOCK_MS = 6L * 60L * 60L * 1000L
        const val CHANNEL_ID = "streamrelay_pipeline"
        const val NOTIFICATION_ID = 7001
        private const val DONE_NOTIFICATION_BASE_ID = 7100
        const val ACTION_START = "com.streamrelay.torrent.START"
        const val ACTION_PAUSE = "com.streamrelay.torrent.PAUSE"
        const val ACTION_RESUME = "com.streamrelay.torrent.RESUME"
        const val ACTION_CANCEL = "com.streamrelay.torrent.CANCEL"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_DELETE_FILES = "delete_files"
        private const val REQ_OPEN_APP = 7000
        private const val REQ_PAUSE_RESUME = 8000
        private const val REQ_CANCEL = 16000
        private val PLACEHOLDER_TORRENT_NAMES = setOf(
            "StreamRelay",
            "Torrent",
            "Magnet Torrent",
            "Unknown"
        )

        fun start(context: Context, taskId: String) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, TorrentPipelineService::class.java).apply {
                    action = ACTION_START
                    putExtra(EXTRA_TASK_ID, taskId)
                }
            )
        }

        fun pause(context: Context, taskId: String) {
            runCatching {
                context.startService(
                    Intent(context, TorrentPipelineService::class.java).apply {
                        action = ACTION_PAUSE
                        putExtra(EXTRA_TASK_ID, taskId)
                    }
                )
            }.onFailure { CrashLogger.error(TAG, "Failed to dispatch ACTION_PAUSE for $taskId", it) }
        }

        fun resume(context: Context, taskId: String) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, TorrentPipelineService::class.java).apply {
                    action = ACTION_RESUME
                    putExtra(EXTRA_TASK_ID, taskId)
                }
            )
        }

        fun cancel(context: Context, taskId: String, deleteFiles: Boolean = true) {
            runCatching {
                context.startService(
                    Intent(context, TorrentPipelineService::class.java).apply {
                        action = ACTION_CANCEL
                        putExtra(EXTRA_TASK_ID, taskId)
                        putExtra(EXTRA_DELETE_FILES, deleteFiles)
                    }
                )
            }.onFailure { CrashLogger.error(TAG, "Failed to dispatch ACTION_CANCEL for $taskId", it) }
        }
    }
}
