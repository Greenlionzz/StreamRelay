package com.streamrelay.torrent.core.torrent

import kotlinx.coroutines.flow.Flow

/** Platform-clean torrent engine boundary — no libtorrent4j types leak outside this package. */
interface TorrentEngine {
    suspend fun start(request: TorrentRequest)
    suspend fun pause(taskId: String)
    suspend fun resume(taskId: String)
    suspend fun cancel(taskId: String, deleteFiles: Boolean = false)
    suspend fun selectFiles(taskId: String, indices: Set<Int>)

    /** Prioritizes [activeFileIndices] for download while keeping task totals intact. */
    suspend fun focusFiles(taskId: String, activeFileIndices: Set<Int>) = Unit

    /** Drops priority of [fileIndex] and optionally deletes its file on disk to free storage. */
    suspend fun releaseFile(taskId: String, fileIndex: Int, deleteFile: Boolean = true) = Unit

    fun observeState(taskId: String): Flow<TorrentState>
    suspend fun resolveFilePath(taskId: String, fileIndex: Int): String?
}
