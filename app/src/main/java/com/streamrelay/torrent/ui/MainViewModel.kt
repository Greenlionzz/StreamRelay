package com.streamrelay.torrent.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.streamrelay.torrent.core.backup.BackupManager
import com.streamrelay.torrent.core.discover.BookCoverLookup
import com.streamrelay.torrent.core.discover.CoverMatchResult
import com.streamrelay.torrent.core.discover.TorrentTitleParser
import com.streamrelay.torrent.core.localfile.LocalAudioFileMeta
import com.streamrelay.torrent.core.localfile.LocalAudioMetadataReader
import com.streamrelay.torrent.core.pipeline.PipelineProgress
import com.streamrelay.torrent.core.pipeline.TorrentUploadCoordinator
import com.streamrelay.torrent.core.seedr.RoutingTorrentEngine
import com.streamrelay.torrent.core.seedr.SEEDR_FREE_LIMIT_BYTES
import com.streamrelay.torrent.core.seedr.SeedrClient
import com.streamrelay.torrent.core.seedr.SeedrDeviceCode
import com.streamrelay.torrent.core.seedr.SeedrTokenPollResult
import com.streamrelay.torrent.core.service.TorrentPipelineService
import com.streamrelay.torrent.core.sync.GistSyncManager
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.core.telegram.TelegramCredentials
import com.streamrelay.torrent.core.torrent.LibTorrentEngine
import com.streamrelay.torrent.core.torrent.TorrentFileInfo
import com.streamrelay.torrent.core.torrent.TorrentFileTree
import com.streamrelay.torrent.core.torrent.TorrentPipelineStatus
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.ChannelDao
import com.streamrelay.torrent.data.local.ChannelEntity
import com.streamrelay.torrent.data.local.TorrentTaskDao
import com.streamrelay.torrent.data.local.TorrentTaskEntity
import com.streamrelay.torrent.data.local.UserPrefs
import com.streamrelay.torrent.ui.discover.PendingTransferDraft
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class MainUiState(
    val authState: TelegramAuthState = TelegramAuthState.Uninitialized,
    val prefs: UserPrefs = UserPrefs(),
    val tasks: List<TorrentTaskEntity> = emptyList(),
    val liveProgress: Map<String, PipelineProgress> = emptyMap(),
    val channels: List<ChannelEntity> = emptyList(),
    val taskCovers: Map<String, String> = emptyMap(),
    val errorBanner: String? = null,
    val refreshingChannels: Boolean = false,
    val syncingGist: Boolean = false,
    val pendingSourceUri: String? = null,
    val pendingIsTorrentFile: Boolean = false,
    val seedrDeviceCode: SeedrDeviceCode? = null,
    val seedrConnecting: Boolean = false,
    val seedrPollStatus: String? = null
)

class MainViewModel(
    private val app: Application,
    private val telegramClient: TelegramClient,
    private val coordinator: TorrentUploadCoordinator,
    private val torrentTaskDao: TorrentTaskDao,
    private val channelDao: ChannelDao,
    private val audiobookDao: AudiobookDao,
    private val appPreferences: AppPreferences,
    private val gistSyncManager: GistSyncManager,
    private val bookCoverLookup: BookCoverLookup,
    private val backupManager: BackupManager,
    private val seedrClient: SeedrClient,
    private val routingEngine: RoutingTorrentEngine,
    private val libTorrentEngine: LibTorrentEngine
) : AndroidViewModel(app) {

    private val transientError = MutableStateFlow<String?>(null)
    private val refreshing = MutableStateFlow(false)
    private val syncingGist = MutableStateFlow(false)
    private val pendingIntentSource = MutableStateFlow<Pair<String, Boolean>?>(null)
    private val seedrDeviceCode = MutableStateFlow<SeedrDeviceCode?>(null)
    private val seedrConnecting = MutableStateFlow(false)
    private val seedrPollStatus = MutableStateFlow<String?>(null)
    private val seedrImmediatePoll = Channel<Unit>(Channel.CONFLATED)
    private var seedrAuthJob: Job? = null

    private val baseState = combine(
        telegramClient.authState,
        appPreferences.prefs,
        torrentTaskDao.observeAll(),
        coordinator.progress,
        channelDao.observeAll()
    ) { auth, prefs, tasks, live, channels ->
        MainUiState(
            authState = auth,
            prefs = prefs,
            tasks = tasks,
            liveProgress = live,
            channels = channels
        )
    }

    private val taskCoversFlow = audiobookDao.observeAll().combine(MutableStateFlow(Unit)) { books, _ ->
        buildMap<String, String> {
            for (book in books) {
                val tid = book.taskId ?: continue
                val cover = book.coverUrl ?: continue
                if (cover.isNotBlank()) put(tid, cover)
            }
        }
    }

    private val seedrFlow = combine(
        seedrDeviceCode,
        seedrConnecting,
        seedrPollStatus
    ) { code, busy, status -> Triple(code, busy, status) }

    val uiState: StateFlow<MainUiState> = combine(
        baseState,
        taskCoversFlow,
        transientError,
        combine(refreshing, syncingGist, pendingIntentSource) { r, g, p -> Triple(r, g, p) },
        seedrFlow
    ) { base, covers, err, (isRefreshing, isGistSyncing, pending), (sCode, sBusy, sStatus) ->
        base.copy(
            taskCovers = covers,
            errorBanner = err,
            refreshingChannels = isRefreshing,
            syncingGist = isGistSyncing,
            pendingSourceUri = pending?.first,
            pendingIsTorrentFile = pending?.second ?: false,
            seedrDeviceCode = sCode,
            seedrConnecting = sBusy,
            seedrPollStatus = sStatus
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainUiState())

    init {
        viewModelScope.launch(Dispatchers.IO) {
            pruneOrphanedCacheDirs()
        }
        viewModelScope.launch {
            val saved = appPreferences.prefs.first()
            if (saved.hasCredentials) {
                runCatching {
                    telegramClient.start(TelegramCredentials(saved.apiId, saved.apiHash))
                }.onFailure { transientError.value = it.message }
            }
        }
        viewModelScope.launch {
            telegramClient.authState.collect { state ->
                if (state is TelegramAuthState.Ready) {
                    refreshChannels()
                    gistSyncManager.scheduleAutoSync(delayMs = 300L)
                }
            }
        }
    }

    private suspend fun pruneOrphanedCacheDirs() {
        runCatching {
            val keptTasks = torrentTaskDao.observeAll().first().filter {
                it.status != "COMPLETED" && it.status != "CANCELLED"
            }
            val keptIds = keptTasks.map { it.id }.toSet()
            val keptTorrentPaths = keptTasks
                .filter { it.isTorrentFile }
                .map { it.sourceUri }
                .toSet()

            val torrentsDir = File(app.cacheDir, "torrents")
            torrentsDir.listFiles()?.forEach { child ->
                if (child.isDirectory && child.name !in keptIds) {
                    child.deleteRecursively()
                }
            }

            val importedDir = File(app.cacheDir, "imported_torrents")
            importedDir.listFiles()?.forEach { file ->
                if (file.isFile && file.absolutePath !in keptTorrentPaths) {
                    file.delete()
                }
            }
        }
    }

    fun clearError() {
        transientError.value = null
    }

    fun onIncomingMagnet(magnetUri: String) {
        pendingIntentSource.value = magnetUri to false
    }

    fun onIncomingTorrentUri(uri: Uri) {
        viewModelScope.launch {
            val path = copyContentUriToCache(uri)
            if (path != null) {
                pendingIntentSource.value = path to true
            } else {
                transientError.value = "Could not read selected .torrent file"
            }
        }
    }

    fun consumePendingSource() {
        pendingIntentSource.value = null
    }

    fun saveAndStartTelegram(apiIdRaw: String, apiHash: String) {
        val apiId = apiIdRaw.trim().toIntOrNull()
        if (apiId == null || apiId <= 0 || apiHash.isBlank()) {
            transientError.value = "Enter a valid Telegram API ID and API Hash"
            return
        }
        viewModelScope.launch {
            appPreferences.saveCredentials(apiId, apiHash)
            runCatching {
                telegramClient.start(TelegramCredentials(apiId, apiHash.trim()))
            }.onFailure { transientError.value = it.message }
        }
    }

    fun submitPhone(phone: String) = launchSafe {
        telegramClient.submitPhoneNumber(phone)
    }

    fun submitCode(code: String) = launchSafe {
        telegramClient.submitCode(code)
    }

    fun submitPassword(password: String) = launchSafe {
        telegramClient.submitPassword(password)
    }

    fun logout() = launchSafe {
        telegramClient.logout()
    }

    fun refreshChannels() {
        viewModelScope.launch {
            refreshing.value = true
            runCatching {
                val list = telegramClient.listPrivateChannels()
                val now = System.currentTimeMillis()
                channelDao.clear()
                channelDao.upsertAll(list.map { ChannelEntity(it.chatId, it.title, now) })
            }.onFailure {
                transientError.value = it.message ?: "Failed to load channels"
            }
            refreshing.value = false
        }
    }

    fun createPrivateChannel(title: String) = launchSafe {
        val created = telegramClient.createPrivateChannel(title)
        channelDao.upsertAll(listOf(ChannelEntity(created.chatId, created.title, System.currentTimeMillis())))
        appPreferences.saveDefaultChat(created.chatId)
    }

    fun selectDefaultChat(chatId: Long) = viewModelScope.launch {
        appPreferences.saveDefaultChat(chatId)
    }

    fun saveSources(
        abbBaseUrl: String,
        abbEnabled: Boolean,
        exttoBaseUrl: String,
        exttoEnabled: Boolean,
        discoverCountry: String
    ) = viewModelScope.launch {
        appPreferences.saveSources(abbBaseUrl, abbEnabled, exttoBaseUrl, exttoEnabled, discoverCountry)
    }

    fun savePlaybackSettings(
        smartRewindEnabled: Boolean,
        skipSilenceEnabled: Boolean,
        volumeBoostEnabled: Boolean,
        skipBackSeconds: Int,
        skipForwardSeconds: Int
    ) = viewModelScope.launch {
        appPreferences.savePlaybackSettings(
            smartRewindEnabled = smartRewindEnabled,
            skipSilenceEnabled = skipSilenceEnabled,
            volumeBoostEnabled = volumeBoostEnabled,
            skipBackSeconds = skipBackSeconds,
            skipForwardSeconds = skipForwardSeconds
        )
    }

    fun saveAutoSleepSettings(
        enabled: Boolean,
        startMinute: Int,
        endMinute: Int,
        durationMinutes: Int,
        rewindSeconds: Int
    ) = viewModelScope.launch {
        appPreferences.saveAutoSleepSettings(enabled, startMinute, endMinute, durationMinutes, rewindSeconds)
    }

    fun saveGoalsAndQueueSettings(
        autoPlayNextInSeries: Boolean,
        yearlyBookGoal: Int,
        dailyMinutesGoal: Int
    ) = viewModelScope.launch {
        appPreferences.saveGoalsAndQueueSettings(autoPlayNextInSeries, yearlyBookGoal, dailyMinutesGoal)
    }

    fun exportBackupToUri(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val json = backupManager.exportJson()
            app.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open destination file.")
        }.onSuccess {
            transientError.value = "Backup exported successfully"
        }.onFailure { err ->
            transientError.value = "Backup failed: ${err.message ?: "unknown error"}"
        }
    }

    fun importBackupFromUri(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val raw = app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("Unable to read backup file.")
            backupManager.importJson(raw)
        }.onSuccess { summary ->
            transientError.value =
                "Restored ${summary.booksRestored} books, ${summary.bookmarksRestored} bookmarks, ${summary.collectionsRestored} collections, ${summary.feedsRestored} feeds"
        }.onFailure { err ->
            transientError.value = "Restore failed: ${err.message ?: "invalid backup file"}"
        }
    }

    fun onAppResumed() {
        if (telegramClient.authState.value is TelegramAuthState.Ready) {
            gistSyncManager.scheduleForegroundSync()
        }
        if (seedrDeviceCode.value != null) {
            checkSeedrAuthNow()
        }
    }

    fun saveGistSettings(token: String, gistId: String, autoSync: Boolean) = viewModelScope.launch {
        val cleanToken = token.trim()
        val normalizedId = GistSyncManager.normalizeGistId(gistId)
        appPreferences.saveGistSettings(
            token = cleanToken,
            gistId = normalizedId,
            autoSync = autoSync
        )
        if (autoSync && cleanToken.isNotBlank()) {
            gistSyncManager.scheduleAutoSync(delayMs = 500L)
        }
    }

    fun syncGistNow(token: String? = null, gistId: String? = null, autoSync: Boolean? = null) {
        if (syncingGist.value) return
        viewModelScope.launch {
            if (token != null && gistId != null && autoSync != null) {
                appPreferences.saveGistSettings(
                    token = token,
                    gistId = GistSyncManager.normalizeGistId(gistId),
                    autoSync = autoSync
                )
            }
            syncingGist.value = true
            runCatching {
                gistSyncManager.syncNow()
            }.onSuccess { result ->
                transientError.value = buildString {
                    append("Gist synced")
                    if (result.pulledCount > 0) append(" · pulled ${result.pulledCount}")
                    if (result.bookmarksPulled > 0) append(" · ${result.bookmarksPulled} bookmarks")
                    if (result.pushed) append(" · uploaded")
                }
            }.onFailure { err ->
                transientError.value = err.message ?: "GitHub Gist sync failed"
            }
            syncingGist.value = false
        }
    }

    fun addTorrent(
        sourceUri: String,
        isTorrentFile: Boolean,
        targetChatId: Long,
        thresholdPercent: Int,
        chunkSizeMb: Int,
        deleteChunksAfterUpload: Boolean,
        linkedBook: PendingTransferDraft? = null,
        engineType: String = TorrentTaskEntity.ENGINE_TORRENT,
        selectedFileIndices: Set<Int> = emptySet(),
        selectedFilePaths: Set<String> = emptySet()
    ) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val saveDir = File(app.cacheDir, "torrents/$id").apply { mkdirs() }
        val extractedName = TorrentTitleParser.extractRawName(sourceUri, isTorrentFile)
        val displayName = linkedBook?.title?.takeIf { it.isNotBlank() }
            ?: extractedName?.let { TorrentTitleParser.parseBookQuery(it).title.ifBlank { it } }
            ?: if (isTorrentFile) "Torrent" else "Magnet Torrent"
        val infoHash = if (!isTorrentFile) {
            TorrentTitleParser.extractInfoHashFromMagnet(sourceUri)
        } else {
            null
        }

        if (engineType == TorrentTaskEntity.ENGINE_SEEDR) {
            val prefs = appPreferences.prefs.first()
            if (!prefs.hasSeedr) {
                transientError.value = "Connect your Seedr account in Settings first."
                return@launch
            }
        }

        appPreferences.saveDefaultChat(targetChatId)
        appPreferences.saveDefaults(thresholdPercent, chunkSizeMb, deleteChunksAfterUpload)

        val task = TorrentTaskEntity(
            id = id,
            sourceUri = sourceUri.trim(),
            isTorrentFile = isTorrentFile,
            infoHash = infoHash,
            name = displayName,
            targetChatId = targetChatId,
            saveDir = saveDir.absolutePath,
            thresholdPercent = thresholdPercent.coerceIn(1, 50),
            chunkSizeBytes = chunkSizeMb.toLong().coerceAtLeast(1L) * 1024L * 1024L,
            deleteChunksAfterUpload = deleteChunksAfterUpload,
            selectedFileIndices = selectedFileIndices.sorted().joinToString(","),
            selectedFilePaths = TorrentFileTree.encodePaths(selectedFilePaths),
            status = TorrentPipelineStatus.FETCHING_METADATA.name,
            createdAt = now,
            updatedAt = now,
            engineType = engineType
        )
        torrentTaskDao.upsert(task)

        if (linkedBook != null) {
            audiobookDao.upsert(
                AudiobookEntity(
                    id = "task:$id",
                    title = linkedBook.title.ifBlank { displayName },
                    author = linkedBook.author,
                    coverUrl = linkedBook.coverUrl,
                    summary = linkedBook.summary,
                    genre = linkedBook.genre,
                    shelf = AudiobookEntity.SHELF_WANT_TO_READ,
                    sourceChatId = targetChatId,
                    taskId = id,
                    infoHash = infoHash,
                    addedAt = now
                )
            )
            gistSyncManager.scheduleAutoSync(delayMs = 500L)
        }

        TorrentPipelineService.start(app, id)
    }

    suspend fun inspectLocalAudioFiles(uris: List<Uri>): List<LocalAudioFileMeta> =
        withContext(Dispatchers.IO) {
            val metas = uris.mapNotNull { uri ->
                runCatching { LocalAudioMetadataReader.inspectUri(app, uri) }.getOrNull()
            }
            LocalAudioMetadataReader.sortNaturally(metas)
        }

    fun addLocalAudioFiles(
        files: List<LocalAudioFileMeta>,
        targetChatId: Long,
        chunkSizeMb: Int,
        deleteStagedAfterUpload: Boolean,
        linkedBook: PendingTransferDraft?,
        releaseYear: Int? = null
    ) = viewModelScope.launch(Dispatchers.IO) {
        if (files.isEmpty()) {
            transientError.value = "Select at least one local audio file."
            return@launch
        }
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val saveDir = File(app.cacheDir, "torrents/$id").apply { mkdirs() }
        val sortedFiles = LocalAudioMetadataReader.sortNaturally(files)
        val copiedPaths = mutableListOf<String>()
        var totalBytes = 0L

        try {
            val usedNames = mutableSetOf<String>()
            sortedFiles.forEachIndexed { idx, meta ->
                val uri = Uri.parse(meta.uriString)
                var safeName = LocalAudioMetadataReader.sanitizeFileName(meta.displayName, idx)
                if (!usedNames.add(safeName.lowercase())) {
                    val base = safeName.substringBeforeLast('.')
                    val ext = safeName.substringAfterLast('.', "")
                    safeName = if (ext.isNotEmpty() && ext != safeName) "${base}_${idx + 1}.$ext" else "${safeName}_${idx + 1}"
                    usedNames.add(safeName.lowercase())
                }
                val outFile = File(saveDir, safeName)
                app.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output, bufferSize = 256 * 1024) }
                } ?: error("Cannot read ${meta.displayName}")
                copiedPaths += outFile.absolutePath
                totalBytes += outFile.length()
            }
        } catch (err: Exception) {
            runCatching { saveDir.deleteRecursively() }
            transientError.value = "Failed preparing local file: ${err.message ?: "storage error"}"
            return@launch
        }

        val derived = LocalAudioMetadataReader.deriveBookQuery(sortedFiles)
        val displayTitle = linkedBook?.title?.takeIf { it.isNotBlank() }
            ?: derived.title.ifBlank { sortedFiles.first().displayName.substringBeforeLast('.') }
        val resolvedAuthor = linkedBook?.author?.takeIf { it.isNotBlank() } ?: derived.author
        val resolvedGenre = linkedBook?.genre?.takeIf { it.isNotBlank() } ?: derived.genre
        val resolvedYear = releaseYear ?: derived.releaseYear
        val totalDurationMs = sortedFiles.sumOf { it.durationMs }

        appPreferences.saveDefaultChat(targetChatId)
        appPreferences.saveDefaults(
            thresholdPercent = appPreferences.prefs.first().defaultThresholdPercent,
            chunkSizeMb = chunkSizeMb,
            deleteChunks = deleteStagedAfterUpload
        )

        val task = TorrentTaskEntity(
            id = id,
            sourceUri = copiedPaths.joinToString("\n"),
            isTorrentFile = false,
            infoHash = null,
            name = displayTitle,
            targetChatId = targetChatId,
            saveDir = saveDir.absolutePath,
            thresholdPercent = 1,
            chunkSizeBytes = chunkSizeMb.toLong().coerceAtLeast(1L) * 1024L * 1024L,
            deleteChunksAfterUpload = deleteStagedAfterUpload,
            status = TorrentPipelineStatus.STREAMING.name,
            totalSizeBytes = totalBytes,
            downloadedBytes = totalBytes,
            contiguousBytes = totalBytes,
            createdAt = now,
            updatedAt = now,
            engineType = TorrentTaskEntity.ENGINE_LOCAL
        )
        torrentTaskDao.upsert(task)

        audiobookDao.upsert(
            AudiobookEntity(
                id = "task:$id",
                title = displayTitle,
                author = resolvedAuthor,
                coverUrl = linkedBook?.coverUrl,
                summary = linkedBook?.summary,
                genre = resolvedGenre,
                releaseYear = resolvedYear,
                durationMs = totalDurationMs,
                totalSizeBytes = totalBytes,
                shelf = AudiobookEntity.SHELF_WANT_TO_READ,
                sourceChatId = targetChatId,
                taskId = id,
                infoHash = null,
                addedAt = now
            )
        )
        gistSyncManager.scheduleAutoSync(delayMs = 500L)
        TorrentPipelineService.start(app, id)
    }

    fun startSeedrDeviceAuth() {
        seedrAuthJob?.cancel()
        seedrImmediatePoll.tryReceive() // clear any stale trigger
        seedrConnecting.value = true
        seedrPollStatus.value = null
        seedrAuthJob = viewModelScope.launch {
            try {
                val code = seedrClient.requestDeviceCode()
                seedrDeviceCode.value = code
                seedrPollStatus.value = "Waiting for approval…"
                val deadline = System.currentTimeMillis() + code.expiresInSeconds * 1000L
                val intervalMs = code.intervalSeconds.coerceIn(3, 10) * 1000L
                var attempt = 0
                while (isActive && System.currentTimeMillis() < deadline) {
                    withTimeoutOrNull(intervalMs) {
                        seedrImmediatePoll.receive()
                    }
                    if (!isActive) break
                    attempt++
                    seedrPollStatus.value = "Checking Seedr (attempt #$attempt)…"
                    val poll = try {
                        seedrClient.pollDeviceToken(code.deviceCode)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (err: Exception) {
                        seedrPollStatus.value = "Network hiccup — retrying (${err.message ?: "offline"})"
                        continue
                    }
                    when (poll) {
                        is SeedrTokenPollResult.Pending -> {
                            seedrPollStatus.value = "Waiting for approval (checked #$attempt)"
                        }
                        is SeedrTokenPollResult.Authorized -> {
                            appPreferences.saveSeedrAuth(poll.accessToken, poll.refreshToken)
                            seedrDeviceCode.value = null
                            seedrConnecting.value = false
                            seedrPollStatus.value = null
                            refreshSeedrQuota()
                            transientError.value = "Seedr connected"
                            return@launch
                        }
                        is SeedrTokenPollResult.Error -> {
                            if (poll.isTerminal) {
                                seedrDeviceCode.value = null
                                seedrConnecting.value = false
                                seedrPollStatus.value = poll.message
                                transientError.value = "Seedr sign-in failed: ${poll.message}"
                                return@launch
                            } else {
                                seedrPollStatus.value = poll.message
                            }
                        }
                    }
                }
                if (isActive) {
                    seedrDeviceCode.value = null
                    seedrConnecting.value = false
                    seedrPollStatus.value = "Code expired. Please request a new code."
                    transientError.value = "Seedr code expired. Please try again."
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                seedrDeviceCode.value = null
                seedrConnecting.value = false
                seedrPollStatus.value = err.message ?: "Failed to connect Seedr"
                transientError.value = err.message ?: "Failed to connect Seedr"
            }
        }
    }

    fun checkSeedrAuthNow() {
        if (seedrDeviceCode.value != null) {
            seedrPollStatus.value = "Checking Seedr…"
            seedrImmediatePoll.trySend(Unit)
        }
    }

    fun cancelSeedrDeviceAuth() {
        seedrAuthJob?.cancel()
        seedrAuthJob = null
        seedrImmediatePoll.tryReceive()
        seedrDeviceCode.value = null
        seedrConnecting.value = false
        seedrPollStatus.value = null
    }

    fun loginSeedrWithPassword(email: String, password: String) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || password.isBlank()) {
            seedrPollStatus.value = "Enter your Seedr email and password."
            return
        }
        seedrAuthJob?.cancel()
        seedrAuthJob = null
        seedrImmediatePoll.tryReceive()
        seedrDeviceCode.value = null
        seedrConnecting.value = true
        seedrPollStatus.value = "Signing in to Seedr…"
        viewModelScope.launch {
            try {
                when (val result = seedrClient.loginWithPassword(cleanEmail, password)) {
                    is SeedrTokenPollResult.Authorized -> {
                        appPreferences.saveSeedrAuth(result.accessToken, result.refreshToken)
                        seedrConnecting.value = false
                        seedrPollStatus.value = null
                        refreshSeedrQuota()
                        transientError.value = "Seedr connected"
                    }
                    is SeedrTokenPollResult.Error -> {
                        seedrConnecting.value = false
                        seedrPollStatus.value = result.message
                    }
                    is SeedrTokenPollResult.Pending -> {
                        seedrConnecting.value = false
                        seedrPollStatus.value = "Seedr did not return a token. Please try again."
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                seedrConnecting.value = false
                seedrPollStatus.value = err.message ?: "Seedr sign-in failed"
            }
        }
    }

    fun refreshSeedrQuota() = viewModelScope.launch(Dispatchers.IO) {
        val prefs = appPreferences.prefs.first()
        var token = prefs.seedrAccessToken
        if (token.isBlank()) return@launch
        runCatching {
            val root = try {
                seedrClient.getRootFolder(token)
            } catch (expired: SeedrClient.SeedrAuthExpiredException) {
                val refresh = prefs.seedrRefreshToken
                if (refresh.isBlank()) throw expired
                when (val refreshed = seedrClient.refreshAccessToken(refresh)) {
                    is SeedrTokenPollResult.Authorized -> {
                        token = refreshed.accessToken
                        appPreferences.saveSeedrAuth(
                            refreshed.accessToken,
                            refreshed.refreshToken.ifBlank { refresh }
                        )
                        seedrClient.getRootFolder(token)
                    }
                    else -> throw expired
                }
            }
            appPreferences.updateSeedrQuota(root.spaceMaxBytes, root.spaceUsedBytes)
        }.onFailure { err ->
            transientError.value = err.message ?: "Could not check Seedr quota"
        }
    }

    fun saveSeedrAutoDelete(enabled: Boolean) = viewModelScope.launch {
        appPreferences.saveSeedrAutoDelete(enabled)
    }

    fun saveUploadConcurrency(count: Int) = viewModelScope.launch {
        appPreferences.saveUploadConcurrency(count)
    }

    fun disconnectSeedr() = viewModelScope.launch {
        cancelSeedrDeviceAuth()
        appPreferences.clearSeedrAuth()
        transientError.value = "Seedr disconnected"
    }

    fun switchTaskToSeedr(id: String) = viewModelScope.launch(Dispatchers.IO) {
        val prefs = appPreferences.prefs.first()
        if (!prefs.hasSeedr) {
            transientError.value = "Connect your Seedr account in Settings first."
            return@launch
        }
        val task = torrentTaskDao.byId(id) ?: return@launch
        if (task.totalSizeBytes > SEEDR_FREE_LIMIT_BYTES && prefs.seedrSpaceMaxBytes <= SEEDR_FREE_LIMIT_BYTES) {
            transientError.value = "File exceeds Seedr free tier's 2 GB limit. Keep using Direct P2P."
            return@launch
        }
        TorrentPipelineService.pause(app, id)
        delay(300L)
        routingEngine.setRoute(id, TorrentTaskEntity.ENGINE_SEEDR)
        torrentTaskDao.updateEngineType(id, TorrentTaskEntity.ENGINE_SEEDR, System.currentTimeMillis())
        TorrentPipelineService.resume(app, id)
    }

    suspend fun extractTorrentName(sourceUri: String, isTorrentFile: Boolean): String? =
        withContext(Dispatchers.IO) {
            TorrentTitleParser.extractRawName(sourceUri, isTorrentFile)
        }

    suspend fun inspectTorrentFiles(
        sourceUri: String,
        isTorrentFile: Boolean
    ): Result<List<TorrentFileInfo>> {
        val tempDir = File(app.cacheDir, "inspect_tmp")
        return libTorrentEngine.inspectTorrent(
            sourceUri = sourceUri,
            isTorrentFile = isTorrentFile,
            tempDir = tempDir
        )
    }

    suspend fun lookupBookCovers(query: String, authorHint: String = ""): CoverMatchResult {
        val country = runCatching { appPreferences.prefs.first().discoverCountry }.getOrDefault("us")
        return bookCoverLookup.lookup(rawQuery = query, authorHint = authorHint, country = country)
    }

    fun pauseTorrent(id: String) = TorrentPipelineService.pause(app, id)

    fun resumeTorrent(id: String) = TorrentPipelineService.resume(app, id)

    fun cancelTorrent(id: String) = TorrentPipelineService.cancel(app, id, deleteFiles = true)

    fun deleteTask(id: String) = viewModelScope.launch(Dispatchers.IO) {
        val task = torrentTaskDao.byId(id)
        if (task != null) {
            File(task.saveDir).deleteRecursively()
        }
        torrentTaskDao.deleteById(id)
    }

    suspend fun copyTorrentToCache(uri: Uri): String? = copyContentUriToCache(uri)

    private suspend fun copyContentUriToCache(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(app.cacheDir, "imported_torrents").apply { mkdirs() }
            val outFile = File(dir, "${UUID.randomUUID()}.torrent")
            app.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext null
            outFile.absolutePath
        }.getOrNull()
    }

    private fun launchSafe(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { transientError.value = it.message ?: "Action failed" }
        }
    }
}
