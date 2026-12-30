package com.streamrelay.torrent.core.seedr

import com.streamrelay.torrent.core.torrent.TorrentEngine
import com.streamrelay.torrent.core.torrent.TorrentRequest
import com.streamrelay.torrent.core.torrent.TorrentState
import com.streamrelay.torrent.data.local.TorrentTaskDao
import com.streamrelay.torrent.data.local.TorrentTaskEntity
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.ExperimentalCoroutinesApi

/**
 * Delegates each task ID to either [torrentEngine] (Direct P2P, default) or [seedrEngine]
 * based on the persisted `TorrentTaskEntity.engineType` column.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoutingTorrentEngine(
    private val torrentEngine: TorrentEngine,
    private val seedrEngine: TorrentEngine,
    private val torrentTaskDao: TorrentTaskDao,
    private val localFileEngine: TorrentEngine? = null
) : TorrentEngine {

    private val routeCache = ConcurrentHashMap<String, String>()

    private fun resolveTarget(type: String): TorrentEngine = when (type) {
        TorrentTaskEntity.ENGINE_SEEDR -> seedrEngine
        TorrentTaskEntity.ENGINE_LOCAL -> localFileEngine ?: torrentEngine
        else -> torrentEngine
    }

    private suspend fun engineFor(taskId: String): TorrentEngine {
        val type = routeCache[taskId] ?: (torrentTaskDao.byId(taskId)?.engineType ?: TorrentTaskEntity.ENGINE_TORRENT)
            .also { routeCache[taskId] = it }
        return resolveTarget(type)
    }

    /** Clears cached routing when a user switches an existing task from Direct P2P to Seedr. */
    fun setRoute(taskId: String, engineType: String) {
        routeCache[taskId] = engineType
    }

    override suspend fun start(request: TorrentRequest) {
        // Always refresh route from DB on start/retry so engine switching takes effect immediately.
        val type = torrentTaskDao.byId(request.taskId)?.engineType ?: TorrentTaskEntity.ENGINE_TORRENT
        routeCache[request.taskId] = type
        resolveTarget(type).start(request)
    }

    override suspend fun pause(taskId: String) = engineFor(taskId).pause(taskId)

    override suspend fun resume(taskId: String) = engineFor(taskId).resume(taskId)

    override suspend fun cancel(taskId: String, deleteFiles: Boolean) {
        val target = engineFor(taskId)
        target.cancel(taskId, deleteFiles)
        if (deleteFiles) {
            routeCache.remove(taskId)
        }
    }

    override suspend fun selectFiles(taskId: String, indices: Set<Int>) =
        engineFor(taskId).selectFiles(taskId, indices)

    override suspend fun focusFiles(taskId: String, activeFileIndices: Set<Int>) =
        engineFor(taskId).focusFiles(taskId, activeFileIndices)

    override suspend fun releaseFile(taskId: String, fileIndex: Int, deleteFile: Boolean) =
        engineFor(taskId).releaseFile(taskId, fileIndex, deleteFile)

    override fun observeState(taskId: String): Flow<TorrentState> = flow {
        val cached = routeCache[taskId]
        val type = cached ?: (torrentTaskDao.byId(taskId)?.engineType ?: TorrentTaskEntity.ENGINE_TORRENT)
            .also { routeCache[taskId] = it }
        emitAll(resolveTarget(type).observeState(taskId))
    }

    override suspend fun resolveFilePath(taskId: String, fileIndex: Int): String? =
        engineFor(taskId).resolveFilePath(taskId, fileIndex)
}
