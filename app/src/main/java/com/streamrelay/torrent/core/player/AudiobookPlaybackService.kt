package com.streamrelay.torrent.core.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.ui.MainActivity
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
 * Media3 [MediaSessionService] providing background audiobook playback, lock-screen controls,
 * noisy-headphone pause, speed control (0.75×–2.5×), sleep timer, and automatic progress persistence.
 */
@OptIn(UnstableApi::class)
class AudiobookPlaybackService : MediaSessionService() {

    private val telegramClient: TelegramClient by inject()
    private val audiobookDao: AudiobookDao by inject()
    private val appPreferences: AppPreferences by inject()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var telegramFactory: TelegramChunkDataSource.Factory? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sleepEndsAtMs: Long = 0L
    private var sleepAtTrackEnd: Boolean = false
    private var lastPausedAtMs: Long = 0L
    private var smartRewindEnabled: Boolean = true
    private var volumeBoostEnabled: Boolean = false

    private val trackCache = mutableMapOf<String, List<AudioTrack>>()

    override fun onCreate() {
        super.onCreate()

        val factory = TelegramChunkDataSource.Factory(telegramClient) { bookId, fileIndex ->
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
            val srSource = factory.createDataSource()
            val fallbackSource = defaultFactory.createDataSource()
            SchemeRoutingDataSource(
                streamScheme = AudioTrack.STREAM_SCHEME,
                primary = srSource,
                fallback = fallbackSource
            )
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(routingFactory))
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
                    if (smartRewindEnabled && pausedAt > 0L) {
                        val pausedFor = System.currentTimeMillis() - pausedAt
                        val rewindMs = SmartRewind.calculateRewindMs(pausedFor)
                        if (rewindMs > 0L && exoPlayer.currentPosition > 0L) {
                            val target = (exoPlayer.currentPosition - rewindMs).coerceAtLeast(0L)
                            exoPlayer.seekTo(target)
                            CrashLogger.info(TAG, "SmartRewind: rewound ${rewindMs / 1000}s after ${pausedFor / 1000}s pause")
                        }
                    }
                    lastPausedAtMs = 0L
                } else {
                    lastPausedAtMs = System.currentTimeMillis()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    startProgressPersistence()
                } else {
                    persistCurrentPosition()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (sleepAtTrackEnd && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    sleepAtTrackEnd = false
                    exoPlayer.pause()
                    exoPlayer.volume = 1f
                    CrashLogger.info(TAG, "Sleep timer (end of track) paused playback")
                }
                persistCurrentPosition()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    sleepAtTrackEnd = false
                    persistCurrentPosition(markFinished = true)
                    serviceScope.launch(Dispatchers.IO) { telegramFactory?.cancelActiveDownload() }
                } else if (playbackState == Player.STATE_IDLE) {
                    serviceScope.launch(Dispatchers.IO) { telegramFactory?.cancelActiveDownload() }
                }
            }
        })

        serviceScope.launch {
            appPreferences.prefs.collect { prefs ->
                smartRewindEnabled = prefs.smartRewindEnabled
                volumeBoostEnabled = prefs.volumeBoostEnabled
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

        val session = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(sessionActivity)
            .setCallback(SessionCallback())
            .build()

        player = exoPlayer
        mediaSession = session
        CrashLogger.info(TAG, "AudiobookPlaybackService created")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val current = player
        if (current == null || !current.playWhenReady || current.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        persistCurrentPosition()
        progressJob?.cancel()
        sleepTimerJob?.cancel()
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        val factory = telegramFactory
        telegramFactory = null
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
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
            while (isActive) {
                delay(PERSIST_INTERVAL_MS)
                val p = player ?: break
                if (p.isPlaying) {
                    persistCurrentPosition()
                } else {
                    break
                }
            }
        }
    }

    private fun persistCurrentPosition(markFinished: Boolean = false) {
        val p = player ?: return
        val item = p.currentMediaItem ?: return
        val bookId = item.mediaMetadata.extras?.getString(EXTRA_BOOK_ID) ?: return
        val trackIndex = item.mediaMetadata.extras?.getInt(EXTRA_TRACK_INDEX, p.currentMediaItemIndex)
            ?: p.currentMediaItemIndex
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val isLastTrack = p.currentMediaItemIndex >= (p.mediaItemCount - 1).coerceAtLeast(0)
        val finished = markFinished || (isLastTrack && dur > 0L && pos >= (dur * 0.98).toLong())
        val shelf = if (finished) AudiobookEntity.SHELF_FINISHED else AudiobookEntity.SHELF_NOW_PLAYING
        val now = System.currentTimeMillis()

        serviceScope.launch(Dispatchers.IO) {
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
        }
    }

    private fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        player?.volume = 1f
        if (minutes == SLEEP_END_OF_TRACK) {
            sleepEndsAtMs = 0L
            sleepAtTrackEnd = true
            return
        }
        sleepAtTrackEnd = false
        if (minutes <= 0) {
            sleepEndsAtMs = 0L
            return
        }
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
            player?.let {
                it.pause()
                it.volume = 1f
            }
            sleepEndsAtMs = 0L
            persistCurrentPosition()
            CrashLogger.info(TAG, "Sleep timer paused playback after fade-out")
        }
    }

    private fun sleepStateBundle(): Bundle = Bundle().apply {
        putLong(EXTRA_SLEEP_END_MS, sleepEndsAtMs)
        putBoolean(EXTRA_SLEEP_AT_TRACK_END, sleepAtTrackEnd)
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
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
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }
    }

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

        override fun getUri(): android.net.Uri? = active?.uri

        override fun close() {
            val target = active
            active = null
            target?.close()
        }
    }

    companion object {
        private const val TAG = "AudiobookPlaybackService"
        private const val PERSIST_INTERVAL_MS = 5_000L
        private const val SLEEP_FADE_OUT_MS = 10_000L
        private const val VOLUME_BOOST_GAIN_MB = 600 // +6 dB gentle speech boost

        const val SLEEP_END_OF_TRACK = -1
        const val EXTRA_BOOK_ID = "sr_book_id"
        const val EXTRA_BOOK_TITLE = "sr_book_title"
        const val EXTRA_BOOK_AUTHOR = "sr_book_author"
        const val EXTRA_COVER_URL = "sr_cover_url"
        const val EXTRA_TRACK_INDEX = "sr_track_index"
        const val EXTRA_TRACK_COUNT = "sr_track_count"
        const val EXTRA_SLEEP_MINUTES = "sr_sleep_minutes"
        const val EXTRA_SLEEP_END_MS = "sr_sleep_end_ms"
        const val EXTRA_SLEEP_AT_TRACK_END = "sr_sleep_at_track_end"

        const val CMD_SET_SLEEP_TIMER = "com.streamrelay.torrent.SET_SLEEP_TIMER"
        const val CMD_GET_SLEEP_END = "com.streamrelay.torrent.GET_SLEEP_END"
        const val CMD_INVALIDATE_BOOK = "com.streamrelay.torrent.INVALIDATE_BOOK"
    }
}
