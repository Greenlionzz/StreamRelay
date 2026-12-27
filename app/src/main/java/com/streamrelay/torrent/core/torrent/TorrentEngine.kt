package com.streamrelay.torrent.core.torrent

import kotlinx.coroutines.flow.Flow

/** Platform-clean torrent engine boundary — no libtorrent4j types leak outside this package. */
interface TorrentEngine {
    suspend fun start(request: TorrentRequest)
    suspend fun pause(taskId: String)
    suspend fun resume(taskId: String)
    suspend fun cancel(taskId: String, deleteFiles: Boolean = false)
    suspend fun selectFiles(taskId: String, indices: Set<Int>)
    fun observeState(taskId: String): Flow<TorrentState>
    suspend fun resolveFilePath(taskId: String, fileIndex: Int): String?
}
