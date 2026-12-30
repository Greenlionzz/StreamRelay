package com.streamrelay.torrent.core.localfile

import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.torrent.TorrentEngine
import com.streamrelay.torrent.core.torrent.TorrentFileInfo
import com.streamrelay.torrent.core.torrent.TorrentRequest
import com.streamrelay.torrent.core.torrent.TorrentState
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * [TorrentEngine] adapter for local audio files already staged on device.
 * Immediately reports 100% downloaded/contiguous metadata so [TorrentUploadCoordinator]
 * can chunk, attach `sr1:` manifests, upload to Telegram, pause/resume, and clean up staged copies.
 */
class LocalFileEngine : TorrentEngine {

    private val states = ConcurrentHashMap<String, MutableStateFlow<TorrentState>>()
    private val fileMaps = ConcurrentHashMap<String, MutableMap<Int, String>>()
    private val saveDirs = ConcurrentHashMap<String, File>()

    override suspend fun start(request: TorrentRequest) = withContext(Dispatchers.IO) {
        val stateFlow = states.getOrPut(request.taskId) {
            MutableStateFlow(TorrentState(taskId = request.taskId))
        }
        val paths = request.sourceUri
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        if (paths.isEmpty()) {
            stateFlow.value = stateFlow.value.copy(errorMessage = "No local audio files attached.")
            return@withContext
        }

        val resolvedFiles = mutableListOf<TorrentFileInfo>()
        val pathMap = ConcurrentHashMap<Int, String>()
        var runningOffset = 0L

        for ((idx, rawPath) in paths.withIndex()) {
            val file = File(rawPath)
            if (!file.exists() || !file.isFile) {
                CrashLogger.error(TAG, "Missing staged local file: $rawPath")
                stateFlow.value = stateFlow.value.copy(
                    errorMessage = "Staged file missing: ${file.name}"
                )
                return@withContext
            }
            val size = file.length()
            if (size <= 0L) continue
            pathMap[idx] = file.absolutePath
            resolvedFiles += TorrentFileInfo(
                index = idx,
                path = file.name,
                name = file.name,
                sizeBytes = size,
                torrentOffset = runningOffset,
                contiguousBytes = size,
                downloadedBytes = size
            )
            runningOffset += size
        }

        if (resolvedFiles.isEmpty()) {
            stateFlow.value = stateFlow.value.copy(errorMessage = "Selected local file(s) are empty.")
            return@withContext
        }

        fileMaps[request.taskId] = pathMap
        saveDirs[request.taskId] = File(request.saveDir)

        val displayName = if (resolvedFiles.size == 1) {
            resolvedFiles.first().name.substringBeforeLast('.')
        } else {
            stateFlow.value.name.ifBlank { resolvedFiles.first().name.substringBeforeLast('.') }
        }

        stateFlow.value = TorrentState(
            taskId = request.taskId,
            infoHash = null,
            name = displayName,
            hasMetadata = true,
            files = resolvedFiles,
            selectedFileIndices = resolvedFiles.map { it.index }.toSet(),
            totalSizeBytes = runningOffset,
            downloadedBytes = runningOffset,
            contiguousBytes = runningOffset,
            pieceLength = 0L,
            downloadSpeedBytesPerSec = 0L,
            peers = 0,
            isPaused = false,
            isFinished = true,
            isCancelled = false,
            errorMessage = null
        )
    }

    override suspend fun pause(taskId: String) {
        states[taskId]?.let { flow ->
            flow.value = flow.value.copy(isPaused = true, downloadSpeedBytesPerSec = 0L)
        }
    }

    override suspend fun resume(taskId: String) {
        states[taskId]?.let { flow ->
            flow.value = flow.value.copy(isPaused = false, errorMessage = null)
        }
    }

    override suspend fun cancel(taskId: String, deleteFiles: Boolean) {
        withContext(Dispatchers.IO) {
            val dir = saveDirs.remove(taskId)
            val map = fileMaps.remove(taskId)
            if (deleteFiles) {
                map?.values?.forEach { path -> runCatching { File(path).delete() } }
                dir?.let { runCatching { it.deleteRecursively() } }
            }
            states[taskId]?.let { flow ->
                flow.value = flow.value.copy(isCancelled = true, downloadSpeedBytesPerSec = 0L)
            }
            if (deleteFiles) {
                states.remove(taskId)
            }
        }
    }

    override suspend fun selectFiles(taskId: String, indices: Set<Int>) = Unit

    override suspend fun focusFiles(taskId: String, activeFileIndices: Set<Int>) = Unit

    override suspend fun releaseFile(taskId: String, fileIndex: Int, deleteFile: Boolean) {
        withContext(Dispatchers.IO) {
            val path = fileMaps[taskId]?.get(fileIndex) ?: return@withContext
            if (deleteFile) {
                val f = File(path)
                if (f.exists() && f.isFile) {
                    val freed = f.length()
                    if (f.delete()) {
                        CrashLogger.info(TAG, "Released staged local file index=$fileIndex (${freed}B freed) task=$taskId")
                    }
                }
            }
        }
    }

    override fun observeState(taskId: String): Flow<TorrentState> =
        states.getOrPut(taskId) { MutableStateFlow(TorrentState(taskId = taskId)) }.asStateFlow()

    override suspend fun resolveFilePath(taskId: String, fileIndex: Int): String? =
        fileMaps[taskId]?.get(fileIndex)

    private companion object {
        const val TAG = "LocalFileEngine"
    }
}
