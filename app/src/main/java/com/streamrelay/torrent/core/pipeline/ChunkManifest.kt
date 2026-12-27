package com.streamrelay.torrent.core.pipeline

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Compact JSON manifest stored in each uploaded Telegram message caption with prefix `sr1:`.
 * Inspired by TeleDrive's ManifestCodec pattern.
 */
@Serializable
data class ChunkManifest(
    @SerialName("v") val version: Int = VERSION,
    @SerialName("tid") val taskId: String,
    @SerialName("fi") val fileIndex: Int,
    @SerialName("n") val fileName: String,
    @SerialName("fs") val fileSizeBytes: Long,
    @SerialName("pc") val chunkCount: Int,
    @SerialName("pi") val chunkIndex: Int,
    @SerialName("po") val chunkOffset: Long,
    @SerialName("ps") val chunkSize: Long,
    @SerialName("ih") val infoHash: String? = null
) {
    companion object {
        const val VERSION = 1
        const val PREFIX = "sr1:"
    }
}

object ChunkManifestCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun encode(manifest: ChunkManifest): String =
        ChunkManifest.PREFIX + json.encodeToString(ChunkManifest.serializer(), manifest)

    fun decode(caption: String): ChunkManifest? =
        if (!caption.startsWith(ChunkManifest.PREFIX)) {
            null
        } else {
            runCatching {
                json.decodeFromString(
                    ChunkManifest.serializer(),
                    caption.removePrefix(ChunkManifest.PREFIX)
                )
            }.getOrNull()
        }
}
