package com.streamrelay.torrent.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.pipeline.PipelineProgress
import com.streamrelay.torrent.core.pipeline.TorrentUploadCoordinator
import com.streamrelay.torrent.core.torrent.TorrentPipelineStatus
import com.streamrelay.torrent.ui.ByteFormat
import com.streamrelay.torrent.ui.MainActivity
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Foreground `dataSync` service running [TorrentUploadCoordinator] with dual-progress notification
 * (Torrent Download %/speed + Telegram Upload %/speed) and Pause/Resume/Cancel actions.
 */
class TorrentPipelineService : LifecycleService() {

    private val coordinator: TorrentUploadCoordinator by inject()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private var notificationJob: Job? = null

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

            ACTION_PAUSE -> if (taskId != null) {
                CrashLogger.info(TAG, "ACTION_PAUSE task=$taskId")
                activeJobs.remove(taskId)?.cancel()
                lifecycleScope.launch {
                    coordinator.pause(taskId)
                    stopIfIdle()
                }
            }

            ACTION_CANCEL -> if (taskId != null) {
                val deleteFiles = intent.getBooleanExtra(EXTRA_DELETE_FILES, false)
                CrashLogger.info(TAG, "ACTION_CANCEL task=$taskId deleteFiles=$deleteFiles")
                activeJobs.remove(taskId)?.cancel()
                lifecycleScope.launch {
                    coordinator.cancel(taskId, deleteFiles)
                    stopIfIdle()
                }
            }
        }
        // START_NOT_STICKY prevents Android from re-delivering stale cancel/start intents after kill.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        notificationJob?.cancel()
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        notificationManager.cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    private fun startTask(taskId: String) {
        if (activeJobs[taskId]?.isActive == true) {
            CrashLogger.info(TAG, "Ignoring duplicate startTask for active task=$taskId")
            return
        }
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

        val job = lifecycleScope.launch {
            var finalStatus = TorrentPipelineStatus.CANCELLED
            var finalName = "StreamRelay"
            try {
                finalStatus = coordinator.run(taskId)
                finalName = coordinator.progress.value[taskId]?.name?.ifBlank { "StreamRelay" }
                    ?: "StreamRelay"
            } finally {
                activeJobs.remove(taskId)
                if (finalStatus == TorrentPipelineStatus.COMPLETED) {
                    postFinishedNotification(taskId, finalName, "Upload completed")
                } else if (finalStatus == TorrentPipelineStatus.FAILED) {
                    val err = coordinator.progress.value[taskId]?.errorMessage ?: "Upload failed"
                    postFinishedNotification(taskId, finalName, err)
                }
                stopIfIdle()
            }
        }
        activeJobs[taskId] = job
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
        if (activeJobs.isEmpty()) {
            notificationJob?.cancel()
            notificationJob = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            notificationManager.cancel(NOTIFICATION_ID)
            stopSelf()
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
        // Include taskId hash so PendingIntent stays unique per task and updates cleanly.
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
            context.startService(
                Intent(context, TorrentPipelineService::class.java).apply {
                    action = ACTION_PAUSE
                    putExtra(EXTRA_TASK_ID, taskId)
                }
            )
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

        fun cancel(context: Context, taskId: String, deleteFiles: Boolean = false) {
            context.startService(
                Intent(context, TorrentPipelineService::class.java).apply {
                    action = ACTION_CANCEL
                    putExtra(EXTRA_TASK_ID, taskId)
                    putExtra(EXTRA_DELETE_FILES, deleteFiles)
                }
            )
        }
    }
}
