package com.streamrelay.torrent.core.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.UserPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerState(
    val currentBookId: String? = null,
    val currentBookTitle: String = "",
    val currentBookAuthor: String = "",
    val currentCoverUrl: String? = null,
    val currentTrackIndex: Int = 0,
    val trackCount: Int = 0,
    val currentTrackTitle: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerRemainingMs: Long = 0L,
    val sleepAtTrackEnd: Boolean = false,
    val sleepMode: Int = SleepTimerLogic.MODE_OFF,
    val autoSleepArmed: Boolean = false,
    val isPodcastEpisode: Boolean = false,
    val skipSilenceEnabled: Boolean = false,
    val volumeBoostEnabled: Boolean = false,
    val skipBackSeconds: Int = UserPrefs.DEFAULT_SKIP_BACK_SEC,
    val skipForwardSeconds: Int = UserPrefs.DEFAULT_SKIP_FORWARD_SEC,
    val statusNotice: String? = null,
    val errorMessage: String? = null
) {
    val hasActiveItem: Boolean get() = currentBookId != null
}

/**
 * UI-facing wrapper around Media3 [MediaController] connected to [AudiobookPlaybackService].
 */
class PlayerController(
    private val context: Context,
    private val audiobookDao: AudiobookDao,
    private val appPreferences: AppPreferences,
    private val gistSyncManager: com.streamrelay.torrent.core.sync.GistSyncManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var tickerJob: Job? = null
    private var sleepEndMs: Long = 0L
    private var sleepAtTrackEnd: Boolean = false
    private var sleepMode: Int = SleepTimerLogic.MODE_OFF
    private var autoSleepArmed: Boolean = false
    private var smartRewindEnabled: Boolean = true

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    init {
        connect()
        scope.launch {
            appPreferences.prefs.collect { prefs ->
                smartRewindEnabled = prefs.smartRewindEnabled
                _state.update {
                    it.copy(
                        skipSilenceEnabled = prefs.skipSilenceEnabled,
                        volumeBoostEnabled = prefs.volumeBoostEnabled,
                        skipBackSeconds = prefs.skipBackSeconds,
                        skipForwardSeconds = prefs.skipForwardSeconds
                    )
                }
            }
        }
        gistSyncManager?.let { syncMgr ->
            scope.launch {
                syncMgr.remoteProgressUpdates.collect { update ->
                    val mc = controller ?: return@collect
                    val activeBookId = _state.value.currentBookId ?: return@collect
                    if (activeBookId != update.bookId) return@collect
                    if (mc.isPlaying || mc.playbackState == Player.STATE_BUFFERING) return@collect
                    if (mc.mediaItemCount == 0) return@collect
                    val targetIdx = update.trackIndex.coerceIn(0, mc.mediaItemCount - 1)
                    val targetPos = update.positionMs.coerceAtLeast(0L)
                    if (targetIdx != mc.currentMediaItemIndex || kotlin.math.abs(targetPos - mc.currentPosition) > 1_500L) {
                        mc.seekTo(targetIdx, targetPos)
                    }
                    if (update.playbackSpeed > 0f && update.playbackSpeed != mc.playbackParameters.speed) {
                        mc.setPlaybackSpeed(update.playbackSpeed.coerceIn(0.75f, 2.5f))
                    }
                    syncFromController(mc)
                }
            }
        }
    }

    private fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, AudiobookPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { mc ->
                    controller = mc
                    mc.addListener(playerListener)
                    syncFromController(mc)
                    fetchSleepTimer(mc)
                    startTicker()
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun playBook(book: AudiobookEntity, trackIndex: Int? = null, positionMs: Long? = null) {
        val tracks = AudioTrackCodec.decode(book.tracksJson)
        if (tracks.isEmpty()) {
            _state.update { it.copy(errorMessage = "No audio tracks found yet. Try Sync Channel.") }
            return
        }

        val startTrackIdx = (trackIndex ?: book.currentTrackIndex).coerceIn(0, tracks.lastIndex)
        val rawStartPosMs = (positionMs ?: book.positionMs).coerceAtLeast(0L)
        val rewindMs = if (positionMs == null && trackIndex == null && smartRewindEnabled && book.lastPlayedAt != null && rawStartPosMs > 0L) {
            SmartRewind.calculateRewindMs((System.currentTimeMillis() - book.lastPlayedAt).coerceAtLeast(0L))
        } else {
            0L
        }
        val startPosMs = (rawStartPosMs - rewindMs).coerceAtLeast(0L)
        val notice = if (rewindMs > 0L) "Rewound ${SmartRewind.formatLabel(rewindMs)} to help you catch up" else null

        _state.update { it.copy(errorMessage = null, statusNotice = notice) }

        scope.launch(Dispatchers.IO) {
            audiobookDao.updateProgress(
                id = book.id,
                trackIndex = startTrackIdx,
                positionMs = startPosMs,
                durationMs = book.durationMs,
                lastPlayedAt = System.currentTimeMillis(),
                shelf = AudiobookEntity.SHELF_NOW_PLAYING
            )
        }

        val mediaItems = tracks.mapIndexed { idx, track ->
            val extras = Bundle().apply {
                putString(AudiobookPlaybackService.EXTRA_BOOK_ID, book.id)
                putString(AudiobookPlaybackService.EXTRA_BOOK_TITLE, book.title)
                putString(AudiobookPlaybackService.EXTRA_BOOK_AUTHOR, book.author)
                putString(AudiobookPlaybackService.EXTRA_COVER_URL, book.coverUrl)
                putInt(AudiobookPlaybackService.EXTRA_TRACK_INDEX, idx)
                putInt(AudiobookPlaybackService.EXTRA_TRACK_COUNT, tracks.size)
            }
            val metadata = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(book.author.ifBlank { book.title })
                .setAlbumTitle(book.title)
                .apply {
                    book.coverUrl?.takeIf { it.isNotBlank() }?.let {
                        setArtworkUri(Uri.parse(it))
                    }
                }
                .setExtras(extras)
                .build()

            MediaItem.Builder()
                .setMediaId("${book.id}:${track.fileIndex}")
                .setUri(track.toStreamUri(book.id))
                .setMimeType(track.mimeType)
                .setMediaMetadata(metadata)
                .build()
        }

        withController { mc ->
            mc.sendCustomCommand(
                SessionCommand(AudiobookPlaybackService.CMD_INVALIDATE_BOOK, Bundle.EMPTY),
                Bundle().apply { putString(AudiobookPlaybackService.EXTRA_BOOK_ID, book.id) }
            )
            mc.setMediaItems(mediaItems, startTrackIdx, startPosMs)
            mc.setPlaybackSpeed(book.playbackSpeed.coerceIn(0.75f, 2.5f))
            mc.prepare()
            mc.play()
            syncFromController(mc)
        }
    }

    fun togglePlayPause() = withController { mc ->
        if (mc.isPlaying) {
            mc.pause()
        } else {
            mc.play()
        }
    }

    fun pause() = withController { mc ->
        mc.pause()
    }

    /** Pauses playback (so progress persists), stops streaming, clears the queue, and dismisses the mini player. */
    fun stopAndClose() = withController { mc ->
        mc.pause()
        mc.stop()
        mc.clearMediaItems()
        sleepEndMs = 0L
        sleepAtTrackEnd = false
        syncFromController(mc)
        gistSyncManager?.scheduleAutoSync(delayMs = 2_000L)
        _state.update {
            it.copy(
                currentBookId = null,
                isPlaying = false,
                isBuffering = false,
                sleepTimerRemainingMs = 0L,
                sleepAtTrackEnd = false,
                errorMessage = null,
                statusNotice = null
            )
        }
    }

    fun seekTo(positionMs: Long) = withController { mc ->
        mc.seekTo(positionMs.coerceAtLeast(0L))
        syncFromController(mc)
    }

    fun skipBy(deltaMs: Long) = withController { mc ->
        val dur = mc.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
        val next = (mc.currentPosition + deltaMs).coerceIn(0L, dur)
        mc.seekTo(next)
        syncFromController(mc)
    }

    fun nextTrack() = withController { mc ->
        if (mc.hasNextMediaItem()) mc.seekToNextMediaItem()
    }

    fun previousTrack() = withController { mc ->
        if (mc.currentPosition > 5_000L || !mc.hasPreviousMediaItem()) {
            mc.seekTo(0L)
        } else {
            mc.seekToPreviousMediaItem()
        }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 2.5f)
        val bookId = _state.value.currentBookId
        withController { mc ->
            mc.setPlaybackSpeed(clamped)
            syncFromController(mc)
        }
        if (bookId != null) {
            scope.launch(Dispatchers.IO) {
                audiobookDao.updateSpeed(bookId, clamped)
                gistSyncManager?.scheduleAutoSync(delayMs = 1_500L)
            }
        }
    }

    fun playPodcastEpisode(
        item: com.streamrelay.torrent.data.local.RssItemEntity,
        feedTitle: String
    ) {
        val streamUrl = item.audioUrl?.takeIf { it.isNotBlank() } ?: run {
            _state.update { it.copy(errorMessage = "Episode has no streamable audio URL.") }
            return
        }
        val extras = Bundle().apply {
            putString(AudiobookPlaybackService.EXTRA_BOOK_ID, "pod:${item.id}")
            putString(AudiobookPlaybackService.EXTRA_PODCAST_ITEM_ID, item.id)
            putString(AudiobookPlaybackService.EXTRA_BOOK_TITLE, item.title)
            putString(AudiobookPlaybackService.EXTRA_BOOK_AUTHOR, item.author ?: feedTitle)
            putString(AudiobookPlaybackService.EXTRA_COVER_URL, item.coverUrl)
            putInt(AudiobookPlaybackService.EXTRA_TRACK_INDEX, 0)
            putInt(AudiobookPlaybackService.EXTRA_TRACK_COUNT, 1)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.author ?: feedTitle)
            .setAlbumTitle(feedTitle)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .apply {
                item.coverUrl?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) }
            }
            .setExtras(extras)
            .build()
        val mediaItem = MediaItem.Builder()
            .setMediaId("pod:${item.id}")
            .setUri(Uri.parse(streamUrl))
            .setMediaMetadata(metadata)
            .build()

        _state.update { it.copy(errorMessage = null, statusNotice = null) }
        withController { mc ->
            mc.setMediaItems(listOf(mediaItem), 0, item.positionMs.coerceAtLeast(0L))
            mc.setPlaybackSpeed(1.0f)
            mc.prepare()
            mc.play()
            syncFromController(mc)
        }
    }

    fun setSleepTimer(minutes: Int) = withController { mc ->
        val future = mc.sendCustomCommand(
            SessionCommand(AudiobookPlaybackService.CMD_SET_SLEEP_TIMER, Bundle.EMPTY),
            Bundle().apply { putInt(AudiobookPlaybackService.EXTRA_SLEEP_MINUTES, minutes) }
        )
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { res ->
                    sleepEndMs = res.extras.getLong(AudiobookPlaybackService.EXTRA_SLEEP_END_MS, 0L)
                    sleepMode = res.extras.getInt(AudiobookPlaybackService.EXTRA_SLEEP_MODE, SleepTimerLogic.MODE_OFF)
                    sleepAtTrackEnd = res.extras.getBoolean(AudiobookPlaybackService.EXTRA_SLEEP_AT_TRACK_END, false)
                    autoSleepArmed = res.extras.getBoolean(AudiobookPlaybackService.EXTRA_AUTO_SLEEP_ARMED, false)
                    updateSleepRemaining()
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun extendSleepTimer(extraMinutes: Int = 5) {
        val remMin = if (sleepEndMs > 0L) {
            (((sleepEndMs - System.currentTimeMillis()).coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()
        } else {
            0
        }
        setSleepTimer((remMin + extraMinutes).coerceIn(1, 180))
    }

    fun toggleSkipSilence() {
        val next = !_state.value.skipSilenceEnabled
        scope.launch { appPreferences.setSkipSilence(next) }
    }

    fun toggleVolumeBoost() {
        val next = !_state.value.volumeBoostEnabled
        scope.launch { appPreferences.setVolumeBoost(next) }
    }

    fun invalidateBookChaptersIfConnected(bookId: String) {
        val mc = controller ?: return
        scope.launch(Dispatchers.Main.immediate) {
            mc.sendCustomCommand(
                SessionCommand(AudiobookPlaybackService.CMD_INVALIDATE_BOOK, Bundle.EMPTY),
                Bundle().apply { putString(AudiobookPlaybackService.EXTRA_BOOK_ID, bookId) }
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null, statusNotice = null) }
    }

    fun release() {
        tickerJob?.cancel()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
    }

    private fun withController(action: (MediaController) -> Unit) {
        val mc = controller
        if (mc != null) {
            action(mc)
        } else {
            connect()
            controllerFuture?.addListener(
                { controller?.let(action) },
                ContextCompat.getMainExecutor(context)
            )
        }
    }

    private fun fetchSleepTimer(mc: MediaController) {
        val future = mc.sendCustomCommand(
            SessionCommand(AudiobookPlaybackService.CMD_GET_SLEEP_END, Bundle.EMPTY),
            Bundle.EMPTY
        )
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { res ->
                    sleepEndMs = res.extras.getLong(AudiobookPlaybackService.EXTRA_SLEEP_END_MS, 0L)
                    sleepMode = res.extras.getInt(AudiobookPlaybackService.EXTRA_SLEEP_MODE, SleepTimerLogic.MODE_OFF)
                    sleepAtTrackEnd = res.extras.getBoolean(AudiobookPlaybackService.EXTRA_SLEEP_AT_TRACK_END, false)
                    autoSleepArmed = res.extras.getBoolean(AudiobookPlaybackService.EXTRA_AUTO_SLEEP_ARMED, false)
                    updateSleepRemaining()
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            var tick = 0
            while (isActive) {
                controller?.let {
                    syncFromController(it)
                    if (tick % 4 == 0) fetchSleepTimer(it)
                }
                updateSleepRemaining()
                tick++
                delay(500L)
            }
        }
    }

    private fun updateSleepRemaining() {
        val rem = if (sleepEndMs > 0L) (sleepEndMs - System.currentTimeMillis()).coerceAtLeast(0L) else 0L
        if (rem == 0L && sleepEndMs > 0L) {
            sleepEndMs = 0L
            if (sleepMode > 0) sleepMode = SleepTimerLogic.MODE_OFF
        }
        val current = _state.value
        if (
            current.sleepTimerRemainingMs != rem ||
            current.sleepAtTrackEnd != sleepAtTrackEnd ||
            current.sleepMode != sleepMode ||
            current.autoSleepArmed != autoSleepArmed
        ) {
            _state.update {
                it.copy(
                    sleepTimerRemainingMs = rem,
                    sleepAtTrackEnd = sleepAtTrackEnd,
                    sleepMode = sleepMode,
                    autoSleepArmed = autoSleepArmed
                )
            }
        }
    }

    private fun syncFromController(mc: MediaController) {
        val item = mc.currentMediaItem
        val extras = item?.mediaMetadata?.extras
        val duration = mc.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val isPodcast = extras?.getString(AudiobookPlaybackService.EXTRA_PODCAST_ITEM_ID) != null
        _state.update { current ->
            current.copy(
                currentBookId = extras?.getString(AudiobookPlaybackService.EXTRA_BOOK_ID),
                currentBookTitle = extras?.getString(AudiobookPlaybackService.EXTRA_BOOK_TITLE)
                    ?: item?.mediaMetadata?.albumTitle?.toString().orEmpty(),
                currentBookAuthor = extras?.getString(AudiobookPlaybackService.EXTRA_BOOK_AUTHOR)
                    ?: item?.mediaMetadata?.artist?.toString().orEmpty(),
                currentCoverUrl = extras?.getString(AudiobookPlaybackService.EXTRA_COVER_URL),
                currentTrackIndex = extras?.getInt(AudiobookPlaybackService.EXTRA_TRACK_INDEX, mc.currentMediaItemIndex)
                    ?: mc.currentMediaItemIndex,
                trackCount = extras?.getInt(AudiobookPlaybackService.EXTRA_TRACK_COUNT, mc.mediaItemCount)
                    ?: mc.mediaItemCount,
                currentTrackTitle = item?.mediaMetadata?.title?.toString().orEmpty(),
                positionMs = mc.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                isPlaying = mc.isPlaying,
                isBuffering = mc.playbackState == Player.STATE_BUFFERING,
                playbackSpeed = mc.playbackParameters.speed,
                isPodcastEpisode = isPodcast
            )
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            controller?.let { syncFromController(it) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val detail = formatPlaybackError(error)
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = detail
                )
            }
        }
    }

    private fun formatPlaybackError(error: PlaybackException): String {
        val messages = mutableListOf<String>()
        var cursor: Throwable? = error.cause
        var depth = 0
        while (cursor != null && depth < 5) {
            val msg = cursor.message?.trim()
            if (!msg.isNullOrBlank() && msg != messages.lastOrNull()) {
                messages += msg
            }
            cursor = cursor.cause
            depth++
        }
        val root = messages.lastOrNull()
        val base = error.localizedMessage?.trim().orEmpty().ifBlank { "Playback failed" }
        return when {
            root != null && !root.equals(base, ignoreCase = true) -> "$base: $root"
            error.errorCodeName.isNotBlank() -> "$base (${error.errorCodeName})"
            else -> base
        }
    }
}
