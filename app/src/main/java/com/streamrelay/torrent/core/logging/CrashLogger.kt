package com.streamrelay.torrent.core.logging

import android.content.Context
import android.os.Build
import android.util.Log
import com.streamrelay.torrent.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Debug-only crash & event logger. Completely disabled (no-op, no handler, no files) in release builds.
 */
object CrashLogger {

    val isEnabled: Boolean = BuildConfig.DEBUG

    private const val MAX_LOG_BYTES = 200_000L
    private const val TAG = "StreamRelay"

    private var logsDir: File? = null
    private var crashFile: File? = null
    private var eventsFile: File? = null
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private val _hasUnseenCrash = MutableStateFlow(false)
    val hasUnseenCrash: StateFlow<Boolean> = _hasUnseenCrash.asStateFlow()

    fun install(context: Context) {
        if (!isEnabled) return
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        synchronized(lock) {
            logsDir = dir
            crashFile = File(dir, "last_crash.txt")
            eventsFile = File(dir, "events.log")
            _hasUnseenCrash.value = crashFile?.exists() == true && (crashFile?.length() ?: 0L) > 0L
        }

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                recordCrash(thread, throwable)
            } catch (_: Throwable) {
                // Never throw inside the crash handler itself.
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        info("App", "StreamRelay ${BuildConfig.VERSION_NAME} started (Android ${Build.VERSION.RELEASE}, ${Build.MODEL})")
    }

    fun recordCrash(thread: Thread, throwable: Throwable) {
        if (!isEnabled) return
        val text = buildString {
            appendLine("=== CRASH REPORT ===")
            appendLine("Time: ${timestamp()}")
            appendLine("App: ${BuildConfig.APPLICATION_ID} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name} (id=${thread.id})")
            appendLine()
            appendLine(Log.getStackTraceString(throwable))
        }
        synchronized(lock) {
            crashFile?.writeText(text)
            appendLineUnlocked("[CRASH] ${thread.name}: ${throwable.javaClass.simpleName}: ${throwable.message}")
            _hasUnseenCrash.value = true
        }
    }

    fun info(tag: String, message: String) {
        if (!isEnabled) return
        runCatching { Log.i(tag, message) }
        synchronized(lock) {
            appendLineUnlocked("${timestamp()} I/$tag: $message")
        }
    }

    fun error(tag: String, message: String, throwable: Throwable? = null) {
        if (!isEnabled) return
        runCatching { Log.e(tag, message, throwable) }
        synchronized(lock) {
            val detail = throwable?.let {
                "\n" + runCatching { Log.getStackTraceString(it) }
                    .getOrElse { _ -> it.stackTraceToString() }
            }.orEmpty()
            appendLineUnlocked("${timestamp()} E/$tag: $message$detail")
        }
    }

    fun readFullReport(): String {
        if (!isEnabled) return ""
        return synchronized(lock) {
            val crash = crashFile?.takeIf { it.exists() }?.readText().orEmpty().trim()
            val events = eventsFile?.takeIf { it.exists() }?.readText().orEmpty().trim()
            buildString {
                if (crash.isNotEmpty()) {
                    appendLine(crash)
                    appendLine()
                } else {
                    appendLine("No uncaught crash recorded.")
                    appendLine()
                }
                appendLine("=== RECENT EVENTS ===")
                if (events.isNotEmpty()) {
                    appendLine(events)
                } else {
                    appendLine("(empty)")
                }
            }
        }
    }

    fun hasCrash(): Boolean {
        if (!isEnabled) return false
        return synchronized(lock) {
            crashFile?.exists() == true && (crashFile?.length() ?: 0L) > 0L
        }
    }

    fun dismissCrashBanner() {
        _hasUnseenCrash.value = false
    }

    fun clear() {
        if (!isEnabled) return
        synchronized(lock) {
            crashFile?.delete()
            eventsFile?.delete()
            _hasUnseenCrash.value = false
        }
    }

    private fun appendLineUnlocked(line: String) {
        val file = eventsFile ?: return
        try {
            if (file.exists() && file.length() > MAX_LOG_BYTES) {
                val tail = file.readText().takeLast((MAX_LOG_BYTES / 2).toInt())
                file.writeText(tail)
            }
            file.appendText(line + "\n")
        } catch (_: Throwable) {
            runCatching { Log.w(TAG, "Failed to persist event log line") }
        }
    }

    private fun timestamp(): String = synchronized(timeFormat) {
        timeFormat.format(Date())
    }
}
