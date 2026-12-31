package com.streamrelay.torrent.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.streamRelayStore by preferencesDataStore(name = "streamrelay_prefs")

data class UserPrefs(
    val apiId: Int = 0,
    val apiHash: String = "",
    val defaultChatId: Long? = null,
    val defaultThresholdPercent: Int = TorrentTaskEntity.DEFAULT_THRESHOLD_PERCENT,
    val defaultChunkSizeMb: Int = 50,
    val uploadConcurrency: Int = DEFAULT_UPLOAD_CONCURRENCY,
    val deleteChunksAfterUpload: Boolean = true,
    val abbBaseUrl: String = DEFAULT_ABB_URL,
    val exttoBaseUrl: String = DEFAULT_EXTTO_URL,
    val abbEnabled: Boolean = true,
    val exttoEnabled: Boolean = true,
    val discoverCountry: String = DEFAULT_COUNTRY,
    val smartRewindEnabled: Boolean = true,
    val skipSilenceEnabled: Boolean = false,
    val volumeBoostEnabled: Boolean = false,
    val skipBackSeconds: Int = DEFAULT_SKIP_BACK_SEC,
    val skipForwardSeconds: Int = DEFAULT_SKIP_FORWARD_SEC,
    val gistToken: String = "",
    val gistId: String = "",
    val gistAutoSync: Boolean = true,
    val gistLastSyncAt: Long = 0L,
    val gistLastSyncStatus: String = "",
    val autoSleepEnabled: Boolean = false,
    val autoSleepStartMinute: Int = DEFAULT_AUTO_SLEEP_START_MIN,
    val autoSleepEndMinute: Int = DEFAULT_AUTO_SLEEP_END_MIN,
    val autoSleepDurationMinutes: Int = DEFAULT_AUTO_SLEEP_DURATION_MIN,
    val sleepRewindSeconds: Int = DEFAULT_SLEEP_REWIND_SEC,
    val autoPlayNextInSeries: Boolean = true,
    val yearlyBookGoal: Int = DEFAULT_YEARLY_BOOK_GOAL,
    val dailyMinutesGoal: Int = DEFAULT_DAILY_MINUTES_GOAL,
    val lastBackupAt: Long = 0L,
    val seedrAccessToken: String = "",
    val seedrRefreshToken: String = "",
    val seedrSpaceMaxBytes: Long = DEFAULT_SEEDR_FREE_LIMIT_BYTES,
    val seedrSpaceUsedBytes: Long = 0L,
    val seedrAutoDelete: Boolean = true
) {
    val hasCredentials: Boolean
        get() = apiId > 0 && apiHash.isNotBlank()

    val hasGistSync: Boolean
        get() = gistToken.isNotBlank()

    val hasSeedr: Boolean
        get() = seedrAccessToken.isNotBlank()

    val seedrAvailableBytes: Long
        get() = (seedrSpaceMaxBytes - seedrSpaceUsedBytes).coerceAtLeast(0L)

    companion object {
        const val DEFAULT_ABB_URL = "https://audiobookbay.lu"
        const val DEFAULT_EXTTO_URL = "https://extto.org"
        const val DEFAULT_COUNTRY = "us"
        const val DEFAULT_UPLOAD_CONCURRENCY = 2
        const val MIN_UPLOAD_CONCURRENCY = 1
        const val MAX_UPLOAD_CONCURRENCY = 3
        const val DEFAULT_SKIP_BACK_SEC = 15
        const val DEFAULT_SKIP_FORWARD_SEC = 30
        const val DEFAULT_AUTO_SLEEP_START_MIN = 22 * 60 + 30
        const val DEFAULT_AUTO_SLEEP_END_MIN = 6 * 60
        const val DEFAULT_AUTO_SLEEP_DURATION_MIN = 20
        const val DEFAULT_SLEEP_REWIND_SEC = 30
        const val DEFAULT_YEARLY_BOOK_GOAL = 12
        const val DEFAULT_DAILY_MINUTES_GOAL = 30
        const val DEFAULT_SEEDR_FREE_LIMIT_BYTES = 2L * 1024L * 1024L * 1024L
    }
}

class AppPreferences(private val context: Context) {

    val prefs: Flow<UserPrefs> = context.streamRelayStore.data.map { data ->
        UserPrefs(
            apiId = data[KEY_API_ID] ?: 0,
            apiHash = data[KEY_API_HASH].orEmpty(),
            defaultChatId = data[KEY_DEFAULT_CHAT_ID],
            defaultThresholdPercent = data[KEY_THRESHOLD] ?: TorrentTaskEntity.DEFAULT_THRESHOLD_PERCENT,
            defaultChunkSizeMb = data[KEY_CHUNK_MB] ?: 50,
            uploadConcurrency = (data[KEY_UPLOAD_CONCURRENCY] ?: UserPrefs.DEFAULT_UPLOAD_CONCURRENCY)
                .coerceIn(UserPrefs.MIN_UPLOAD_CONCURRENCY, UserPrefs.MAX_UPLOAD_CONCURRENCY),
            deleteChunksAfterUpload = data[KEY_DELETE_CHUNKS] ?: true,
            abbBaseUrl = data[KEY_ABB_URL]?.takeIf { it.isNotBlank() } ?: UserPrefs.DEFAULT_ABB_URL,
            exttoBaseUrl = data[KEY_EXTTO_URL]?.takeIf { it.isNotBlank() } ?: UserPrefs.DEFAULT_EXTTO_URL,
            abbEnabled = data[KEY_ABB_ENABLED] ?: true,
            exttoEnabled = data[KEY_EXTTO_ENABLED] ?: true,
            discoverCountry = data[KEY_COUNTRY]?.takeIf { it.isNotBlank() } ?: UserPrefs.DEFAULT_COUNTRY,
            smartRewindEnabled = data[KEY_SMART_REWIND] ?: true,
            skipSilenceEnabled = data[KEY_SKIP_SILENCE] ?: false,
            volumeBoostEnabled = data[KEY_VOLUME_BOOST] ?: false,
            skipBackSeconds = (data[KEY_SKIP_BACK_SEC] ?: UserPrefs.DEFAULT_SKIP_BACK_SEC).coerceIn(5, 120),
            skipForwardSeconds = (data[KEY_SKIP_FORWARD_SEC] ?: UserPrefs.DEFAULT_SKIP_FORWARD_SEC).coerceIn(5, 120),
            gistToken = data[KEY_GIST_TOKEN].orEmpty(),
            gistId = data[KEY_GIST_ID].orEmpty(),
            gistAutoSync = data[KEY_GIST_AUTO_SYNC] ?: true,
            gistLastSyncAt = data[KEY_GIST_LAST_SYNC_AT] ?: 0L,
            gistLastSyncStatus = data[KEY_GIST_LAST_SYNC_STATUS].orEmpty(),
            autoSleepEnabled = data[KEY_AUTO_SLEEP_ENABLED] ?: false,
            autoSleepStartMinute = (data[KEY_AUTO_SLEEP_START] ?: UserPrefs.DEFAULT_AUTO_SLEEP_START_MIN).coerceIn(0, 1439),
            autoSleepEndMinute = (data[KEY_AUTO_SLEEP_END] ?: UserPrefs.DEFAULT_AUTO_SLEEP_END_MIN).coerceIn(0, 1439),
            autoSleepDurationMinutes = (data[KEY_AUTO_SLEEP_DURATION] ?: UserPrefs.DEFAULT_AUTO_SLEEP_DURATION_MIN).coerceIn(5, 180),
            sleepRewindSeconds = (data[KEY_SLEEP_REWIND_SEC] ?: UserPrefs.DEFAULT_SLEEP_REWIND_SEC).coerceIn(0, 300),
            autoPlayNextInSeries = data[KEY_AUTO_PLAY_SERIES] ?: true,
            yearlyBookGoal = (data[KEY_YEARLY_BOOK_GOAL] ?: UserPrefs.DEFAULT_YEARLY_BOOK_GOAL).coerceIn(1, 365),
            dailyMinutesGoal = (data[KEY_DAILY_MINUTES_GOAL] ?: UserPrefs.DEFAULT_DAILY_MINUTES_GOAL).coerceIn(5, 480),
            lastBackupAt = data[KEY_LAST_BACKUP_AT] ?: 0L,
            seedrAccessToken = data[KEY_SEEDR_ACCESS_TOKEN].orEmpty(),
            seedrRefreshToken = data[KEY_SEEDR_REFRESH_TOKEN].orEmpty(),
            seedrSpaceMaxBytes = data[KEY_SEEDR_SPACE_MAX] ?: UserPrefs.DEFAULT_SEEDR_FREE_LIMIT_BYTES,
            seedrSpaceUsedBytes = data[KEY_SEEDR_SPACE_USED] ?: 0L,
            seedrAutoDelete = data[KEY_SEEDR_AUTO_DELETE] ?: true
        )
    }

    suspend fun saveCredentials(apiId: Int, apiHash: String) {
        context.streamRelayStore.edit {
            it[KEY_API_ID] = apiId
            it[KEY_API_HASH] = apiHash.trim()
        }
    }

    suspend fun saveDefaultChat(chatId: Long) {
        context.streamRelayStore.edit { it[KEY_DEFAULT_CHAT_ID] = chatId }
    }

    suspend fun saveDefaults(thresholdPercent: Int, chunkSizeMb: Int, deleteChunks: Boolean) {
        context.streamRelayStore.edit {
            it[KEY_THRESHOLD] = thresholdPercent.coerceIn(1, 50)
            it[KEY_CHUNK_MB] = chunkSizeMb.coerceIn(10, 2000)
            it[KEY_DELETE_CHUNKS] = deleteChunks
        }
    }

    suspend fun saveUploadConcurrency(count: Int) {
        context.streamRelayStore.edit {
            it[KEY_UPLOAD_CONCURRENCY] = count.coerceIn(
                UserPrefs.MIN_UPLOAD_CONCURRENCY,
                UserPrefs.MAX_UPLOAD_CONCURRENCY
            )
        }
    }

    suspend fun saveSources(
        abbBaseUrl: String,
        abbEnabled: Boolean,
        exttoBaseUrl: String,
        exttoEnabled: Boolean,
        discoverCountry: String
    ) {
        context.streamRelayStore.edit {
            it[KEY_ABB_URL] = abbBaseUrl.trim().trimEnd('/').ifBlank { UserPrefs.DEFAULT_ABB_URL }
            it[KEY_ABB_ENABLED] = abbEnabled
            it[KEY_EXTTO_URL] = exttoBaseUrl.trim().trimEnd('/').ifBlank { UserPrefs.DEFAULT_EXTTO_URL }
            it[KEY_EXTTO_ENABLED] = exttoEnabled
            it[KEY_COUNTRY] = discoverCountry.trim().lowercase().ifBlank { UserPrefs.DEFAULT_COUNTRY }
        }
    }

    suspend fun savePlaybackSettings(
        smartRewindEnabled: Boolean,
        skipSilenceEnabled: Boolean,
        volumeBoostEnabled: Boolean,
        skipBackSeconds: Int,
        skipForwardSeconds: Int
    ) {
        context.streamRelayStore.edit {
            it[KEY_SMART_REWIND] = smartRewindEnabled
            it[KEY_SKIP_SILENCE] = skipSilenceEnabled
            it[KEY_VOLUME_BOOST] = volumeBoostEnabled
            it[KEY_SKIP_BACK_SEC] = skipBackSeconds.coerceIn(5, 120)
            it[KEY_SKIP_FORWARD_SEC] = skipForwardSeconds.coerceIn(5, 120)
        }
    }

    suspend fun saveAutoSleepSettings(
        enabled: Boolean,
        startMinute: Int,
        endMinute: Int,
        durationMinutes: Int,
        rewindSeconds: Int
    ) {
        context.streamRelayStore.edit {
            it[KEY_AUTO_SLEEP_ENABLED] = enabled
            it[KEY_AUTO_SLEEP_START] = startMinute.coerceIn(0, 1439)
            it[KEY_AUTO_SLEEP_END] = endMinute.coerceIn(0, 1439)
            it[KEY_AUTO_SLEEP_DURATION] = durationMinutes.coerceIn(5, 180)
            it[KEY_SLEEP_REWIND_SEC] = rewindSeconds.coerceIn(0, 300)
        }
    }

    suspend fun saveGoalsAndQueueSettings(
        autoPlayNextInSeries: Boolean,
        yearlyBookGoal: Int,
        dailyMinutesGoal: Int
    ) {
        context.streamRelayStore.edit {
            it[KEY_AUTO_PLAY_SERIES] = autoPlayNextInSeries
            it[KEY_YEARLY_BOOK_GOAL] = yearlyBookGoal.coerceIn(1, 365)
            it[KEY_DAILY_MINUTES_GOAL] = dailyMinutesGoal.coerceIn(5, 480)
        }
    }

    suspend fun recordBackupTimestamp(timestampMs: Long) {
        context.streamRelayStore.edit { it[KEY_LAST_BACKUP_AT] = timestampMs }
    }

    suspend fun saveGistSettings(token: String, gistId: String, autoSync: Boolean) {
        context.streamRelayStore.edit {
            it[KEY_GIST_TOKEN] = token.trim()
            it[KEY_GIST_ID] = gistId.trim()
            it[KEY_GIST_AUTO_SYNC] = autoSync
        }
    }

    suspend fun updateGistId(gistId: String) {
        context.streamRelayStore.edit { it[KEY_GIST_ID] = gistId.trim() }
    }

    suspend fun recordGistSyncResult(timestampMs: Long, status: String) {
        context.streamRelayStore.edit {
            it[KEY_GIST_LAST_SYNC_AT] = timestampMs
            it[KEY_GIST_LAST_SYNC_STATUS] = status
        }
    }

    suspend fun setSkipSilence(enabled: Boolean) {
        context.streamRelayStore.edit { it[KEY_SKIP_SILENCE] = enabled }
    }

    suspend fun setVolumeBoost(enabled: Boolean) {
        context.streamRelayStore.edit { it[KEY_VOLUME_BOOST] = enabled }
    }

    suspend fun saveSeedrAuth(accessToken: String, refreshToken: String = "") {
        context.streamRelayStore.edit {
            it[KEY_SEEDR_ACCESS_TOKEN] = accessToken.trim()
            it[KEY_SEEDR_REFRESH_TOKEN] = refreshToken.trim()
        }
    }

    suspend fun updateSeedrQuota(spaceMaxBytes: Long, spaceUsedBytes: Long) {
        context.streamRelayStore.edit {
            if (spaceMaxBytes > 0L) it[KEY_SEEDR_SPACE_MAX] = spaceMaxBytes
            it[KEY_SEEDR_SPACE_USED] = spaceUsedBytes.coerceAtLeast(0L)
        }
    }

    suspend fun saveSeedrAutoDelete(enabled: Boolean) {
        context.streamRelayStore.edit { it[KEY_SEEDR_AUTO_DELETE] = enabled }
    }

    suspend fun clearSeedrAuth() {
        context.streamRelayStore.edit {
            it[KEY_SEEDR_ACCESS_TOKEN] = ""
            it[KEY_SEEDR_REFRESH_TOKEN] = ""
            it[KEY_SEEDR_SPACE_USED] = 0L
        }
    }

    private companion object {
        val KEY_API_ID = intPreferencesKey("api_id")
        val KEY_API_HASH = stringPreferencesKey("api_hash")
        val KEY_DEFAULT_CHAT_ID = longPreferencesKey("default_chat_id")
        val KEY_THRESHOLD = intPreferencesKey("threshold_percent")
        val KEY_CHUNK_MB = intPreferencesKey("chunk_size_mb")
        val KEY_UPLOAD_CONCURRENCY = intPreferencesKey("upload_concurrency")
        val KEY_DELETE_CHUNKS = booleanPreferencesKey("delete_chunks")
        val KEY_ABB_URL = stringPreferencesKey("abb_base_url")
        val KEY_EXTTO_URL = stringPreferencesKey("extto_base_url")
        val KEY_ABB_ENABLED = booleanPreferencesKey("abb_enabled")
        val KEY_EXTTO_ENABLED = booleanPreferencesKey("extto_enabled")
        val KEY_COUNTRY = stringPreferencesKey("discover_country")
        val KEY_SMART_REWIND = booleanPreferencesKey("smart_rewind_enabled")
        val KEY_SKIP_SILENCE = booleanPreferencesKey("skip_silence_enabled")
        val KEY_VOLUME_BOOST = booleanPreferencesKey("volume_boost_enabled")
        val KEY_SKIP_BACK_SEC = intPreferencesKey("skip_back_seconds")
        val KEY_SKIP_FORWARD_SEC = intPreferencesKey("skip_forward_seconds")
        val KEY_GIST_TOKEN = stringPreferencesKey("gist_token")
        val KEY_GIST_ID = stringPreferencesKey("gist_id")
        val KEY_GIST_AUTO_SYNC = booleanPreferencesKey("gist_auto_sync")
        val KEY_GIST_LAST_SYNC_AT = longPreferencesKey("gist_last_sync_at")
        val KEY_GIST_LAST_SYNC_STATUS = stringPreferencesKey("gist_last_sync_status")
        val KEY_AUTO_SLEEP_ENABLED = booleanPreferencesKey("auto_sleep_enabled")
        val KEY_AUTO_SLEEP_START = intPreferencesKey("auto_sleep_start_minute")
        val KEY_AUTO_SLEEP_END = intPreferencesKey("auto_sleep_end_minute")
        val KEY_AUTO_SLEEP_DURATION = intPreferencesKey("auto_sleep_duration_minutes")
        val KEY_SLEEP_REWIND_SEC = intPreferencesKey("sleep_rewind_seconds")
        val KEY_AUTO_PLAY_SERIES = booleanPreferencesKey("auto_play_next_in_series")
        val KEY_YEARLY_BOOK_GOAL = intPreferencesKey("yearly_book_goal")
        val KEY_DAILY_MINUTES_GOAL = intPreferencesKey("daily_minutes_goal")
        val KEY_LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val KEY_SEEDR_ACCESS_TOKEN = stringPreferencesKey("seedr_access_token")
        val KEY_SEEDR_REFRESH_TOKEN = stringPreferencesKey("seedr_refresh_token")
        val KEY_SEEDR_SPACE_MAX = longPreferencesKey("seedr_space_max_bytes")
        val KEY_SEEDR_SPACE_USED = longPreferencesKey("seedr_space_used_bytes")
        val KEY_SEEDR_AUTO_DELETE = booleanPreferencesKey("seedr_auto_delete")
    }
}
