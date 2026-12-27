package com.streamrelay.torrent.core.player

import android.net.Uri
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class AudioChunk(
    val chunkIndex: Int,
    val remoteFileId: String,
    val messageId: Long,
    val offset: Long,
    val sizeBytes: Long
)

@Serializable
data class AudioTrack(
    val fileIndex: Int,
    val title: String,
    val fileName: String,
    val mimeType: String = "audio/mpeg",
    val totalSizeBytes: Long,
    val chunks: List<AudioChunk>
) {
    /** Canonical URI intercepted by [TelegramChunkDataSource] in ExoPlayer. */
    fun toStreamUri(audiobookId: String): String =
        Uri.Builder()
            .scheme(STREAM_SCHEME)
            .authority("track")
            .appendQueryParameter("book", audiobookId)
            .appendQueryParameter("file", fileIndex.toString())
            .build()
            .toString()

    companion object {
        const val STREAM_SCHEME = "sr"
    }
}

object AudioTrackCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val listSerializer = ListSerializer(AudioTrack.serializer())

    fun encode(tracks: List<AudioTrack>): String =
        json.encodeToString(listSerializer, tracks)

    fun decode(raw: String): List<AudioTrack> {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return runCatching {
            json.decodeFromString(listSerializer, raw)
        }.getOrDefault(emptyList())
    }
}
