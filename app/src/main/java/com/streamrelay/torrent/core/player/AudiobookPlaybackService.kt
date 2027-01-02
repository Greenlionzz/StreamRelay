package com.streamrelay.torrent.core.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.streamrelay.torrent.core.library.LibraryOrganizer
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.stats.StatsCalculator
import com.streamrelay.torrent.core.sync.GistSyncManager
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.CollectionDao
import com.streamrelay.torrent.data.local.ListenEventDao
import com.streamrelay.torrent.data.local.ListenEventEntity
import com.streamrelay.torrent.data.local.ListeningSessionDao
import com.streamrelay.torrent.data.local.ListeningSessionEntity
import com.streamrelay.torrent.data.local.RssDao
import com.streamrelay.torrent.ui.MainActivity
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Media3 [MediaLibraryService] providing background audiobook & podcast streaming,
 * Android Auto browse/search tree, smart rewind, skip silence, voice boost,
 * End-of-Chapter / End-of-Next-Chapter / Auto Sleep Timer with post-sleep rewind,
 * Up Next queue & auto-play next in series, listen history recovery logging,
 * and active listening session tracking.
 */
@OptIn(UnstableApi::class)
class AudiobookPlaybackService : MediaLibraryService() {

    private val telegramClient: TelegramClient by inject()
    private val sharedChunkCache: SharedChunkCache by inject()
    private val audiobookDao: AudiobookDao by inject()
    private val collectionDao: CollectionDao by inject()
    private val listenEventDao: ListenEventDao by inject()
    private val listeningSessionDao: ListeningSessionDao by inject()
    private val rssDao: RssDao by inject()
    private val appPreferences: AppPreferences by inject()
    private val gistSyncManager: GistSyncManager by inject()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var telegramFactory: TelegramChunkDataSource.Factory? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var retryJob: Job? = null

    private var sleepEndsAtMs: Long = 0L
    private var sleepMode: Int = SleepTimerLogic.MODE_OFF
    private var sleepTargetChapterEndMs: Long = 0L
    private var sleepTargetTrackIndex: Int = -1
    private var autoSleepArmed: Boolean = false

    private var lastPausedAtMs: Long = 0L
    private var smartRewindEnabled: Boolean = true
    private var volumeBoostEnabled: Boolean = false
    private var autoSleepEnabled: Boolean = false
    private var autoSleepStartMinute: Int = 22 * 60 + 30
    private var autoSleepEndMinute: Int = 6 * 60
    private var autoSleepDurationMinutes: Int = 20
    private var sleepRewindSeconds: Int = 30
    private var autoPlayNextInSeries: Boolean = true

    private var activeChaptersBookId: String? = null
    private var activeChapters: List<AudioChapter> = emptyList()
    private var statsTickBookId: String? = null
    private var statsUnflushedSeconds: Long = 0L
    private var lastPlayTickMs: Long = 0L
    private var lastKnownPositionMs: Long = 0L
    private var lastKnownTrackIndex: Int = -1
    private var lastPeriodicGistSyncMs: Long = 0L
    private var playbackRetryCount: Int = 0

    private val trackCache = mutableMapOf<String, List<AudioTrack>>()

    override fun onCreate() {
        super.onCreate()

        val factory = TelegramChunkDataSource.Factory(telegramClient, sharedChunkCache) { bookId, fileIndex ->
            val cached = synchronized(trackCache) { trackCache[bookId] }
            val tracks = cached ?: run {
                val loaded = audiobookDao.byId(bookId)?.let { AudioTrackCodec.decode(it.tracksJson) }.orEmpty()
                synchronized(trackCache) { trackCache[bookId] = loaded }
                loaded
            }
            tracks.firstOrNull { it.fileIndex == fileIndex }
        }
        telegramFactory = factory

        val defaultFactory = DefaultDataSource.Factory(this)
        val routingFactory = androidx.media3.datasource.DataSource.Factory {
            SchemeRoutingDataSource(
                streamScheme = AudioTrack.STREAM_SCHEME,
                primary = factory.createDataSource(),
                fallback = defaultFactory.createDataSource()
            )
        }

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                30_000, // minBufferMs
                90_000, // maxBufferMs
                2_000,  // bufferForPlaybackMs
                4_000   // bufferForPlaybackAfterRebufferMs
            )
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(routingFactory, extractorsFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(15_000L)
            .setSeekForwardIncrementMs(30_000L)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                applyLoudnessBoost(audioSessionId, volumeBoostEnabled)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) {
                    val pausedAt = lastPausedAtMs
                    if (smartRewindEnabled && pausedAt > 0L && exoPlayer.playbackState == Player.STATE_READY) {
                        val pausedFor = System.currentTimeMillis() - pausedAt
                        val rewindMs = SmartRewind.calculateRewindMs(pausedFor)
                        if (rewindMs > 0L && exoPlayer.currentPosition > 0L) {
                            val target = (exoPlayer.currentPosition - rewindMs).coerceAtLeast(0L)
                            exoPlayer.seekTo(target)
                            CrashLogger.info(TAG, "SmartRewind: rewound ${rewindMs / 1000}s after ${pausedFor / 1000}s pause")
                        }
                    }
                    lastPausedAtMs = 0L
                    maybeArmAutoSleepTimer()
                    logEvent(exoPlayer, ListenEventEntity.TYPE_PLAY, "Resumed")
                } else {
                    lastPausedAtMs = System.currentTimeMillis()
                    logEvent(exoPlayer, ListenEventEntity.TYPE_PAUSE, "Paused")
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    lastPlayTickMs = System.currentTimeMillis()
                    startProgressPersistence()
                } else {
                    accumulateStatsTick(exoPlayer)
                    flushListeningStats()
                    persistCurrentPosition(triggerGistSync = true)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    val delta = kotlin.math.abs(newPosition.positionMs - oldPosition.positionMs)
                    if (delta >= SEEK_LOG_THRESHOLD_MS) {
                        logEvent(
                            exoPlayer,
                            ListenEventEntity.TYPE_SEEK,
                            "Seeked from ${ChapterCodec.formatMs(oldPosition.positionMs)}"
                        )
                    }
                    persistCurrentPosition(triggerGistSync = true)
                }
                lastKnownPositionMs = newPosition.positionMs
                lastKnownTrackIndex = newPosition.mediaItemIndex
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    lastPausedAtMs = 0L
                    playbackRetryCount = 0
                    retryJob?.cancel()
                }
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    (sleepMode == SleepTimerLogic.MODE_END_OF_CHAPTER || sleepMode == SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER)
                ) {
                    if (sleepMode == SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER && sleepTargetChapterEndMs == 0L) {
                        // Advance one more track before pausing.
                        sleepMode = SleepTimerLogic.MODE_END_OF_CHAPTER
                    } else {
                        triggerSleepPause(exoPlayer, "End of chapter")
                    }
                }
                loadChaptersForCurrentItem(exoPlayer)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    logEvent(exoPlayer, ListenEventEntity.TYPE_CHAPTER_CHANGE, "Next track")
                }
                persistCurrentPosition(triggerGistSync = true)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    playbackRetryCount = 0
                } else if (playbackState == Player.STATE_ENDED) {
                    retryJob?.cancel()
                    playbackRetryCount = 0
                    accumulateStatsTick(exoPlayer)
                    flushListeningStats()
                    if (sleepMode != SleepTimerLogic.MODE_OFF) {
                        clearSleepState()
                    }
                    val currentItem = exoPlayer.currentMediaItem
                    val podcastId = currentItem?.mediaMetadata?.extras?.getString(EXTRA_PODCAST_ITEM_ID)
                    val bookId = currentItem?.mediaMetadata?.extras?.getString(EXTRA_BOOK_ID)
                    logEvent(exoPlayer, ListenEventEntity.TYPE_FINISHED, "Finished")
                    persistCurrentPosition(markFinished = true, triggerGistSync = true)
                    serviceScope.launch(Dispatchers.IO) { telegramFactory?.cancelActiveDownload() }
                    if (podcastId == null && bookId != null) {
                        serviceScope.launch { advanceQueueOrSeriesAfterEnd(bookId) }
                    }
                } else if (playbackState == Player.STATE_IDLE) {
                    flushListeningStats()
                    serviceScope.launch(Dispatchers.IO) { telegramFactory?.cancelActiveDownload() }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val msg = "${error.errorCodeName}: ${error.cause?.message ?: error.message.orEmpty()}"
                CrashLogger.error(TAG, "ExoPlayer error: $msg", error)
                val isRecoverableIo = error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                val isHardMissingChunk = msg.contains("Missing audio chunk", ignoreCase = true) ||
                    msg.contains("No uploaded Telegram chunks", ignoreCase = true) ||
                    msg.contains("Audiobook track not found", ignoreCase = true)
                if (isRecoverableIo && !isHardMissingChunk && playbackRetryCount < MAX_PLAYBACK_RETRIES && exoPlayer.mediaItemCount > 0) {
                    val attempt = ++playbackRetryCount
                    val resumeIdx = lastKnownTrackIndex.takeIf { it in 0 until exoPlayer.mediaItemCount }
                        ?: exoPlayer.currentMediaItemIndex
                    val resumePos = lastKnownPositionMs.takeIf { it > 0L }
                        ?: exoPlayer.currentPosition.coerceAtLeast(0L)
                    CrashLogger.info(TAG, "Retrying playback ($attempt/$MAX_PLAYBACK_RETRIES) at track=$resumeIdx pos=${resumePos}ms")
                    retryJob?.cancel()
                    retryJob = serviceScope.launch {
                        delay(1_500L * attempt)
                        val p = player ?: return@launch
                        if (p.mediaItemCount == 0 || p.playbackState != Player.STATE_IDLE || !p.playWhenReady) return@launch
                        p.seekTo(resumeIdx.coerceIn(0, p.mediaItemCount - 1), resumePos)
                        p.prepare()
                        p.play()
                    }
                }
            }
        })

        serviceScope.launch {
            appPreferences.prefs.collect { prefs ->
                smartRewindEnabled = prefs.smartRewindEnabled
                volumeBoostEnabled = prefs.volumeBoostEnabled
                autoSleepEnabled = prefs.autoSleepEnabled
                autoSleepStartMinute = prefs.autoSleepStartMinute
                autoSleepEndMinute = prefs.autoSleepEndMinute
                autoSleepDurationMinutes = prefs.autoSleepDurationMinutes
                sleepRewindSeconds = prefs.sleepRewindSeconds
                autoPlayNextInSeries = prefs.autoPlayNextInSeries
                exoPlayer.skipSilenceEnabled = prefs.skipSilenceEnabled
                applyLoudnessBoost(exoPlayer.audioSessionId, prefs.volumeBoostEnabled)
            }
        }

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val session = MediaLibrarySession.Builder(this, exoPlayer, LibraryCallback())
            .setSessionActivity(sessionActivity)
            .build()

        player = exoPlayer
        mediaLibrarySession = session
        CrashLogger.info(TAG, "AudiobookPlaybackService (MediaLibraryService) created")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val current = player
        if (current == null || !current.playWhenReady || current.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        retryJob?.cancel()
        player?.let { accumulateStatsTick(it) }
        flushListeningStats()
        persistCurrentPosition(triggerGistSync = true, useDetachedScope = true)
        progressJob?.cancel()
        sleepTimerJob?.cancel()
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        val factory = telegramFactory
        telegramFactory = null
        mediaLibrarySession?.run {
            player.release()
            release()
        }
        mediaLibrarySession = null
        player = null
        if (factory != null) {
            CoroutineScope(Dispatchers.IO).launch { factory.release() }
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun applyLoudnessBoost(audioSessionId: Int, enabled: Boolean) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == 0) return
        runCatching {
            if (!enabled) {
                loudnessEnhancer?.enabled = false
                return
            }
            val current = loudnessEnhancer
            if (current == null) {
                loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                    setTargetGain(VOLUME_BOOST_GAIN_MB)
                    this.enabled = true
                }
            } else {
                current.setTargetGain(VOLUME_BOOST_GAIN_MB)
                current.enabled = true
            }
        }
    }

    private fun startProgressPersistence() {
        if (progressJob?.isActive == true) return
        progressJob = serviceScope.launch {
            var tickCount = 0
            while (isActive) {
                delay(TICK_INTERVAL_MS)
                val p = player ?: break
                if (!p.isPlaying) break
                lastKnownPositionMs = p.currentPosition.coerceAtLeast(0L)
                lastKnownTrackIndex = p.currentMediaItemIndex
                accumulateStatsTick(p)
                checkChapterSleepBoundary(p)
                tickCount++
                if (tickCount % PERSIST_EVERY_N_TICKS == 0) {
                    val now = System.currentTimeMillis()
                    val shouldPush = now - lastPeriodicGistSyncMs >= PERIODIC_GIST_SYNC_INTERVAL_MS
                    if (shouldPush) lastPeriodicGistSyncMs = now
                    persistCurrentPosition(triggerGistSync = shouldPush)
                }
                if (tickCount % STATS_FLUSH_EVERY_N_TICKS == 0) {
                    flushListeningStats()
                }
            }
        }
    }

    private fun accumulateStatsTick(p: ExoPlayer) {
        val now = System.currentTimeMillis()
        val item = p.currentMediaItem
        val bookId = item?.mediaMetadata?.extras?.getString(EXTRA_BOOK_ID)
        val podcastId = item?.mediaMetadata?.extras?.getString(EXTRA_PODCAST_ITEM_ID)
        if (podcastId == null && bookId != null && p.isPlaying && lastPlayTickMs > 0L) {
            val deltaSec = ((now - lastPlayTickMs) / 1_000L).coerceIn(0L, 15L)
            if (statsTickBookId != null && statsTickBookId != bookId) {
                flushListeningStats()
            }
            statsTickBookId = bookId
            statsUnflushedSeconds += deltaSec
        }
        lastPlayTickMs = if (p.isPlaying) now else 0L
    }

    private fun flushListeningStats() {
        val bookId = statsTickBookId ?: return
        val sec = statsUnflushedSeconds
        if (sec <= 0L) return
        statsUnflushedSeconds = 0L
        val dateKey = StatsCalculator.todayKey()
        val now = System.currentTimeMillis()
        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                val existing = listeningSessionDao.get(dateKey, bookId)
                listeningSessionDao.upsert(
                    ListeningSessionEntity(
                        dateKey = dateKey,
                        audiobookId = bookId,
                        secondsListened = (existing?.secondsListened ?: 0L) + sec,
                        updatedAt = now
                    )
                )
            }
        }
    }

    private fun loadChaptersForCurrentItem(p: ExoPlayer) {
        val bookId = p.currentMediaItem?.mediaMetadata?.extras?.getString(EXTRA_BOOK_ID)
        if (bookId == null) {
            activeChaptersBookId = null
            activeChapters = emptyList()
            return
        }
        if (bookId == activeChaptersBookId) return
        serviceScope.launch(Dispatchers.IO) {
            val book = audiobookDao.byId(bookId)
            activeChaptersBookId = bookId
            activeChapters = book?.let { ChapterCodec.decode(it.chaptersJson) }.orEmpty()
        }
    }

    private fun checkChapterSleepBoundary(p: ExoPlayer) {
        if (sleepMode != SleepTimerLogic.MODE_END_OF_CHAPTER &&
            sleepMode != SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER
        ) return
        val targetEnd = sleepTargetChapterEndMs
        if (targetEnd <= 0L) return
        if (sleepTargetTrackIndex >= 0 && p.currentMediaItemIndex != sleepTargetTrackIndex) return
        if (p.currentPosition >= targetEnd - 250L) {
            triggerSleepPause(p, "End of chapter")
        }
    }

    private fun maybeArmAutoSleepTimer() {
        if (!autoSleepEnabled || sleepMode != SleepTimerLogic.MODE_OFF || sleepEndsAtMs > 0L) return
        val now = LocalTime.now()
        val minuteOfDay = now.hour * 60 + now.minute
        if (SleepTimerLogic.isWithinAutoSleepWindow(minuteOfDay, autoSleepStartMinute, autoSleepEndMinute)) {
            setSleepTimerMinutes(autoSleepDurationMinutes, fromAuto = true)
            CrashLogger.info(TAG, "Auto-sleep armed for ${autoSleepDurationMinutes}m")
        }
    }

    private fun clearSleepState() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepEndsAtMs = 0L
        sleepMode = SleepTimerLogic.MODE_OFF
        sleepTargetChapterEndMs = 0L
        sleepTargetTrackIndex = -1
        autoSleepArmed = false
        player?.volume = 1f
    }

    private fun triggerSleepPause(p: ExoPlayer, reason: String) {
        val rewound = SleepTimerLogic.applySleepRewind(p.currentPosition, sleepRewindSeconds)
        p.pause()
        p.volume = 1f
        if (rewound != p.currentPosition) {
            p.seekTo(rewound)
        }
        clearSleepState()
        logEvent(p, ListenEventEntity.TYPE_SLEEP_PAUSE, "$reason (rewound ${sleepRewindSeconds}s)")
        persistCurrentPosition(triggerGistSync = true)
        CrashLogger.info(TAG, "Sleep timer paused: $reason")
    }

    private fun setSleepTimerMinutes(minutes: Int, fromAuto: Boolean = false) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        player?.volume = 1f
        autoSleepArmed = fromAuto

        when {
            minutes == SleepTimerLogic.MODE_END_OF_CHAPTER || minutes == SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER -> {
                sleepEndsAtMs = 0L
                sleepMode = minutes
                val offset = if (minutes == SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER) 1 else 0
                val p = player
                if (p != null) {
                    val trackIdx = p.currentMediaItem?.mediaMetadata?.extras?.getInt(EXTRA_TRACK_INDEX, p.currentMediaItemIndex)
                        ?: p.currentMediaItemIndex
                    val targetEnd = SleepTimerLogic.findChapterEndInTrack(
                        chapters = activeChapters,
                        trackIndex = trackIdx,
                        positionMs = p.currentPosition,
                        offsetChapters = offset
                    )
                    sleepTargetChapterEndMs = targetEnd ?: 0L
                    sleepTargetTrackIndex = if (targetEnd != null) p.currentMediaItemIndex else -1
                } else {
                    sleepTargetChapterEndMs = 0L
                    sleepTargetTrackIndex = -1
                }
            }
            minutes <= 0 -> clearSleepState()
            else -> {
                sleepMode = minutes
                sleepTargetChapterEndMs = 0L
                sleepTargetTrackIndex = -1
                val durationMs = minutes * 60_000L
                sleepEndsAtMs = System.currentTimeMillis() + durationMs
                sleepTimerJob = serviceScope.launch {
                    val fadeMs = minOf(SLEEP_FADE_OUT_MS, durationMs)
                    val waitBeforeFade = (durationMs - fadeMs).coerceAtLeast(0L)
                    if (waitBeforeFade > 0L) delay(waitBeforeFade)
                    val steps = 20
                    val stepDelay = (fadeMs / steps).coerceAtLeast(100L)
                    for (step in 1..steps) {
                        val p = player ?: break
                        p.volume = (1f - step.toFloat() / steps.toFloat()).coerceIn(0f, 1f)
                        delay(stepDelay)
                    }
                    player?.let { triggerSleepPause(it, "Sleep timer (${minutes}m)") }
                }
            }
        }
    }

    private fun logEvent(p: ExoPlayer, eventType: String, note: String?) {
        val item = p.currentMediaItem ?: return
        val extras = item.mediaMetadata.extras ?: return
        if (extras.getString(EXTRA_PODCAST_ITEM_ID) != null) return
        val bookId = extras.getString(EXTRA_BOOK_ID) ?: return
        val bookTitle = extras.getString(EXTRA_BOOK_TITLE).orEmpty()
        val trackIndex = extras.getInt(EXTRA_TRACK_INDEX, p.currentMediaItemIndex)
        val posMs = p.currentPosition.coerceAtLeast(0L)
        val now = System.currentTimeMillis()
        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                listenEventDao.insert(
                    ListenEventEntity(
                        id = UUID.randomUUID().toString(),
                        audiobookId = bookId,
                        bookTitle = bookTitle,
                        eventType = eventType,
                        trackIndex = trackIndex,
                        positionMs = posMs,
                        sourceDevice = "local",
                        note = note,
                        createdAt = now
                    )
                )
                listenEventDao.pruneOld()
            }
        }
    }

    private fun persistCurrentPosition(
        markFinished: Boolean = false,
        triggerGistSync: Boolean = false,
        useDetachedScope: Boolean = false
    ) {
        val p = player ?: return
        val item = p.currentMediaItem ?: return
        val extras = item.mediaMetadata.extras ?: return
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val podcastId = extras.getString(EXTRA_PODCAST_ITEM_ID)
        if (podcastId != null) {
            val played = markFinished || (dur > 0L && pos >= (dur * 0.96).toLong())
            val writeScope = if (useDetachedScope) CoroutineScope(Dispatchers.IO) else serviceScope
            writeScope.launch(Dispatchers.IO) {
                runCatching { rssDao.updateEpisodeProgress(podcastId, if (played && dur > 0L) dur else pos, dur, played) }
            }
            return
        }

        val bookId = extras.getString(EXTRA_BOOK_ID) ?: return
        val trackIndex = extras.getInt(EXTRA_TRACK_INDEX, p.currentMediaItemIndex)
        val isLastTrack = p.currentMediaItemIndex >= (p.mediaItemCount - 1).coerceAtLeast(0)
        val finished = markFinished || (isLastTrack && dur > 0L && pos >= (dur * 0.98).toLong())
        val shelf = if (finished) AudiobookEntity.SHELF_FINISHED else AudiobookEntity.SHELF_NOW_PLAYING
        val now = System.currentTimeMillis()
        val writeScope = if (useDetachedScope) CoroutineScope(Dispatchers.IO) else serviceScope

        writeScope.launch(Dispatchers.IO) {
            runCatching {
                audiobookDao.updateProgress(
                    id = bookId,
                    trackIndex = trackIndex,
                    positionMs = if (finished && dur > 0L) dur else pos,
                    durationMs = dur,
                    lastPlayedAt = now,
                    shelf = shelf
                )
            }
            if (triggerGistSync) {
                gistSyncManager.scheduleAutoSync(delayMs = if (useDetachedScope) 500L else 1_500L)
            }
        }
    }

    private suspend fun advanceQueueOrSeriesAfterEnd(finishedBookId: String) {
        val nextBook = runCatching {
            val queued = audiobookDao.getQueuedBooks().filter { it.id != finishedBookId && it.hasPlayableAudio }
            if (queued.isNotEmpty()) {
                val head = queued.first()
                audiobookDao.updateQueueOrder(head.id, null)
                head
            } else if (autoPlayNextInSeries) {
                val all = audiobookDao.getAll()
                val finished = all.firstOrNull { it.id == finishedBookId } ?: return@runCatching null
                LibraryOrganizer.findNextInSeries(finished, all)
            } else {
                null
            }
        }.getOrNull() ?: return

        val p = player ?: return
        val items = buildMediaItemsForBook(nextBook)
        if (items.isEmpty()) return
        activeChaptersBookId = nextBook.id
        activeChapters = ChapterCodec.decode(nextBook.chaptersJson)
        val startIdx = nextBook.currentTrackIndex.coerceIn(0, items.lastIndex)
        p.setMediaItems(items, startIdx, nextBook.positionMs.coerceAtLeast(0L))
        p.setPlaybackSpeed(nextBook.playbackSpeed.coerceIn(0.75f, 2.5f))
        p.prepare()
        p.play()
        CrashLogger.info(TAG, "Auto-advanced to next book: ${nextBook.title}")
    }

    private fun buildMediaItemsForBook(book: AudiobookEntity): List<MediaItem> {
        val tracks = AudioTrackCodec.decode(book.tracksJson)
        return tracks.mapIndexed { idx, track ->
            val extras = Bundle().apply {
                putString(EXTRA_BOOK_ID, book.id)
                putString(EXTRA_BOOK_TITLE, book.title)
                putString(EXTRA_BOOK_AUTHOR, book.author)
                putString(EXTRA_COVER_URL, book.coverUrl)
                putInt(EXTRA_TRACK_INDEX, idx)
                putInt(EXTRA_TRACK_COUNT, tracks.size)
            }
            val metadata = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(book.author.ifBlank { book.title })
                .setAlbumTitle(book.title)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .apply {
                    book.coverUrl?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) }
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
    }

    private fun sleepStateBundle(): Bundle = Bundle().apply {
        putLong(EXTRA_SLEEP_END_MS, sleepEndsAtMs)
        putInt(EXTRA_SLEEP_MODE, sleepMode)
        putBoolean(EXTRA_SLEEP_AT_TRACK_END, sleepMode == SleepTimerLogic.MODE_END_OF_CHAPTER || sleepMode == SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER)
        putBoolean(EXTRA_AUTO_SLEEP_ARMED, autoSleepArmed)
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SessionCommand(CMD_SET_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(CMD_GET_SLEEP_END, Bundle.EMPTY))
                .add(SessionCommand(CMD_INVALIDATE_BOOK, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_SET_SLEEP_TIMER -> {
                    val minutes = args.getInt(EXTRA_SLEEP_MINUTES, 0)
                    setSleepTimerMinutes(minutes)
                    return Futures.immediateFuture(
                        SessionResult(SessionResult.RESULT_SUCCESS, sleepStateBundle())
                    )
                }

                CMD_GET_SLEEP_END -> {
                    return Futures.immediateFuture(
                        SessionResult(SessionResult.RESULT_SUCCESS, sleepStateBundle())
                    )
                }

                CMD_INVALIDATE_BOOK -> {
                    val bookId = args.getString(EXTRA_BOOK_ID)
                    if (bookId != null) {
                        synchronized(trackCache) { trackCache.remove(bookId) }
                        if (bookId == activeChaptersBookId) {
                            activeChaptersBookId = null
                        }
                    }
                    lastPausedAtMs = 0L
                    playbackRetryCount = 0
                    retryJob?.cancel()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = browsableItem(ROOT_ID, "StreamRelay", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = com.google.common.util.concurrent.SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                val items = runCatching { loadBrowseChildren(parentId) }.getOrDefault(emptyList())
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = com.google.common.util.concurrent.SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch(Dispatchers.IO) {
                val bookId = mediaId.removePrefix(BOOK_PREFIX)
                val book = audiobookDao.byId(bookId)
                if (book != null) {
                    future.set(LibraryResult.ofItem(bookBrowseItem(book), null))
                } else {
                    future.set(LibraryResult.ofError(SessionResult.RESULT_ERROR_BAD_VALUE))
                }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            serviceScope.launch(Dispatchers.IO) {
                val q = query.trim().lowercase()
                val matches = audiobookDao.getAll().count {
                    it.hasPlayableAudio && (it.title.lowercase().contains(q) || it.author.lowercase().contains(q))
                }
                session.notifySearchResultChanged(browser, query, matches, params)
            }
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = com.google.common.util.concurrent.SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                val q = query.trim().lowercase()
                val matches = audiobookDao.getAll()
                    .filter { it.hasPlayableAudio && (it.title.lowercase().contains(q) || it.author.lowercase().contains(q)) }
                    .map(::bookBrowseItem)
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(matches), params))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val future = com.google.common.util.concurrent.SettableFuture.create<MutableList<MediaItem>>()
            serviceScope.launch(Dispatchers.IO) {
                val resolved = mutableListOf<MediaItem>()
                for (item in mediaItems) {
                    if (item.localConfiguration != null) {
                        resolved += item
                    } else if (item.mediaId.startsWith(BOOK_PREFIX)) {
                        val book = audiobookDao.byId(item.mediaId.removePrefix(BOOK_PREFIX))
                        if (book != null) {
                            resolved += buildMediaItemsForBook(book)
                        }
                    }
                }
                future.set(resolved)
            }
            return future
        }
    }

    private suspend fun loadBrowseChildren(parentId: String): List<MediaItem> {
        val allBooks = audiobookDao.getAll().filter { it.hasPlayableAudio }
        return when {
            parentId == ROOT_ID -> listOf(
                browsableItem(NODE_CONTINUE, "Continue Listening", MediaMetadata.MEDIA_TYPE_FOLDER_AUDIO_BOOKS),
                browsableItem(NODE_QUEUE, "Up Next", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                browsableItem(NODE_SERIES, "Series", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                browsableItem(NODE_COLLECTIONS, "Collections", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                browsableItem(NODE_CHANNEL, "Library", MediaMetadata.MEDIA_TYPE_FOLDER_AUDIO_BOOKS)
            )
            parentId == NODE_CONTINUE -> allBooks
                .filter { it.shelf == AudiobookEntity.SHELF_NOW_PLAYING || it.positionMs > 0L }
                .sortedByDescending { it.lastPlayedAt ?: 0L }
                .map(::bookBrowseItem)
            parentId == NODE_QUEUE -> allBooks
                .filter { it.queueOrder != null }
                .sortedBy { it.queueOrder }
                .map(::bookBrowseItem)
            parentId == NODE_SERIES -> LibraryOrganizer.groupBySeries(allBooks).map {
                browsableItem("$SERIES_PREFIX${it.name}", "${it.name} (${it.totalCount})", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS)
            }
            parentId.startsWith(SERIES_PREFIX) -> {
                val name = parentId.removePrefix(SERIES_PREFIX)
                LibraryOrganizer.groupBySeries(allBooks).firstOrNull { it.name == name }
                    ?.books?.map(::bookBrowseItem).orEmpty()
            }
            parentId == NODE_COLLECTIONS -> collectionDao.getCollections().map {
                browsableItem("$COLLECTION_PREFIX${it.id}", it.name, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
            }
            parentId.startsWith(COLLECTION_PREFIX) -> {
                val colId = parentId.removePrefix(COLLECTION_PREFIX)
                val byId = allBooks.associateBy { it.id }
                collectionDao.getAllCollectionBooks()
                    .filter { it.collectionId == colId }
                    .sortedBy { it.position }
                    .mapNotNull { byId[it.audiobookId]?.let(::bookBrowseItem) }
            }
            parentId == NODE_CHANNEL -> allBooks.sortedBy { it.title.lowercase() }.map(::bookBrowseItem)
            else -> emptyList()
        }
    }

    private fun browsableItem(id: String, title: String, mediaType: Int): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setMediaType(mediaType)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()

    private fun bookBrowseItem(book: AudiobookEntity): MediaItem =
        MediaItem.Builder()
            .setMediaId("$BOOK_PREFIX${book.id}")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(book.title)
                    .setArtist(book.author.ifBlank { null })
                    .setAlbumTitle(book.seriesName ?: book.title)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .apply {
                        book.coverUrl?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) }
                    }
                    .build()
            )
            .build()

    /** Routes `sr://` URIs to [TelegramChunkDataSource] and everything else to [DefaultDataSource]. */
    private class SchemeRoutingDataSource(
        private val streamScheme: String,
        private val primary: androidx.media3.datasource.DataSource,
        private val fallback: androidx.media3.datasource.DataSource
    ) : androidx.media3.datasource.DataSource {
        private var active: androidx.media3.datasource.DataSource? = null

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            primary.addTransferListener(transferListener)
            fallback.addTransferListener(transferListener)
        }

        override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
            val target = if (dataSpec.uri.scheme.equals(streamScheme, ignoreCase = true)) primary else fallback
            active = target
            return target.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): Uri? = active?.uri

        override fun close() {
            val target = active
            active = null
            target?.close()
        }
    }

    companion object {
        private const val TAG = "AudiobookPlaybackService"
        private const val TICK_INTERVAL_MS = 1_000L
        private const val PERSIST_EVERY_N_TICKS = 5
        private const val STATS_FLUSH_EVERY_N_TICKS = 30
        private const val PERIODIC_GIST_SYNC_INTERVAL_MS = 60_000L
        private const val MAX_PLAYBACK_RETRIES = 2
        private const val SEEK_LOG_THRESHOLD_MS = 10_000L
        private const val SLEEP_FADE_OUT_MS = 10_000L
        private const val VOLUME_BOOST_GAIN_MB = 600 // +6 dB gentle speech boost

        private const val ROOT_ID = "sr_root"
        private const val NODE_CONTINUE = "sr_continue"
        private const val NODE_QUEUE = "sr_queue"
        private const val NODE_SERIES = "sr_series"
        private const val NODE_COLLECTIONS = "sr_collections"
        private const val NODE_CHANNEL = "sr_channel"
        private const val SERIES_PREFIX = "sr_series:"
        private const val COLLECTION_PREFIX = "sr_col:"
        private const val BOOK_PREFIX = "sr_book:"

        const val SLEEP_END_OF_TRACK = SleepTimerLogic.MODE_END_OF_CHAPTER
        const val SLEEP_END_OF_NEXT_CHAPTER = SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER

        const val EXTRA_BOOK_ID = "sr_book_id"
        const val EXTRA_BOOK_TITLE = "sr_book_title"
        const val EXTRA_BOOK_AUTHOR = "sr_book_author"
        const val EXTRA_COVER_URL = "sr_cover_url"
        const val EXTRA_TRACK_INDEX = "sr_track_index"
        const val EXTRA_TRACK_COUNT = "sr_track_count"
        const val EXTRA_PODCAST_ITEM_ID = "sr_podcast_item_id"
        const val EXTRA_SLEEP_MINUTES = "sr_sleep_minutes"
        const val EXTRA_SLEEP_END_MS = "sr_sleep_end_ms"
        const val EXTRA_SLEEP_MODE = "sr_sleep_mode"
        const val EXTRA_SLEEP_AT_TRACK_END = "sr_sleep_at_track_end"
        const val EXTRA_AUTO_SLEEP_ARMED = "sr_auto_sleep_armed"

        const val CMD_SET_SLEEP_TIMER = "com.streamrelay.torrent.SET_SLEEP_TIMER"
        const val CMD_GET_SLEEP_END = "com.streamrelay.torrent.GET_SLEEP_END"
        const val CMD_INVALIDATE_BOOK = "com.streamrelay.torrent.INVALIDATE_BOOK"
    }
}
