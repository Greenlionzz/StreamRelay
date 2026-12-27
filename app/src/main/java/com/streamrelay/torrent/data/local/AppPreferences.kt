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
    val deleteChunksAfterUpload: Boolean = true,
    val abbBaseUrl: String = DEFAULT_ABB_URL,
    val exttoBaseUrl: String = DEFAULT_EXTTO_URL,
    val abbEnabled: Boolean = true,
    val exttoEnabled: Boolean = true,
    val discoverCountry: String = DEFAULT_COUNTRY
) {
    val hasCredentials: Boolean
        get() = apiId > 0 && apiHash.isNotBlank()

    companion object {
        const val DEFAULT_ABB_URL = "https://audiobookbay.lu"
        const val DEFAULT_EXTTO_URL = "https://extto.org"
        const val DEFAULT_COUNTRY = "us"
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
            deleteChunksAfterUpload = data[KEY_DELETE_CHUNKS] ?: true,
            abbBaseUrl = data[KEY_ABB_URL]?.takeIf { it.isNotBlank() } ?: UserPrefs.DEFAULT_ABB_URL,
            exttoBaseUrl = data[KEY_EXTTO_URL]?.takeIf { it.isNotBlank() } ?: UserPrefs.DEFAULT_EXTTO_URL,
            abbEnabled = data[KEY_ABB_ENABLED] ?: true,
            exttoEnabled = data[KEY_EXTTO_ENABLED] ?: true,
            discoverCountry = data[KEY_COUNTRY]?.takeIf { it.isNotBlank() } ?: UserPrefs.DEFAULT_COUNTRY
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

    private companion object {
        val KEY_API_ID = intPreferencesKey("api_id")
        val KEY_API_HASH = stringPreferencesKey("api_hash")
        val KEY_DEFAULT_CHAT_ID = longPreferencesKey("default_chat_id")
        val KEY_THRESHOLD = intPreferencesKey("threshold_percent")
        val KEY_CHUNK_MB = intPreferencesKey("chunk_size_mb")
        val KEY_DELETE_CHUNKS = booleanPreferencesKey("delete_chunks")
        val KEY_ABB_URL = stringPreferencesKey("abb_base_url")
        val KEY_EXTTO_URL = stringPreferencesKey("extto_base_url")
        val KEY_ABB_ENABLED = booleanPreferencesKey("abb_enabled")
        val KEY_EXTTO_ENABLED = booleanPreferencesKey("extto_enabled")
        val KEY_COUNTRY = stringPreferencesKey("discover_country")
    }
}
