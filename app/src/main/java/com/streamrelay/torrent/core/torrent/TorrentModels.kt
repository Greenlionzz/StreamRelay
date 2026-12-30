package com.streamrelay.torrent.core.torrent

/** Lifecycle statuses for a torrent-to-Telegram streaming pipeline task. */
enum class TorrentPipelineStatus(val label: String) {
    FETCHING_METADATA("Fetching Metadata"),
    BUFFERING("Buffering"),
    STREAMING("Downloading & Uploading"),
    FINALIZING("Finalizing"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED

    companion object {
        fun fromStored(value: String): TorrentPipelineStatus =
            entries.firstOrNull { it.name == value } ?: FETCHING_METADATA
    }
}

data class TorrentFileInfo(
    val index: Int,
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val torrentOffset: Long,
    val contiguousBytes: Long = 0L,
    val downloadedBytes: Long = 0L
)

data class TorrentRequest(
    val taskId: String,
    val sourceUri: String,
    val isTorrentFile: Boolean,
    val saveDir: String,
    val selectedFileIndices: Set<Int> = emptySet(),
    val selectedFilePaths: Set<String> = emptySet()
)

data class TorrentState(
    val taskId: String,
    val infoHash: String? = null,
    val name: String = "",
    val hasMetadata: Boolean = false,
    val files: List<TorrentFileInfo> = emptyList(),
    val selectedFileIndices: Set<Int> = emptySet(),
    val totalSizeBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val contiguousBytes: Long = 0L,
    val pieceLength: Long = 0L,
    val downloadSpeedBytesPerSec: Long = 0L,
    val peers: Int = 0,
    val isPaused: Boolean = false,
    val isFinished: Boolean = false,
    val isCancelled: Boolean = false,
    val errorMessage: String? = null
)

data class ChunkRef(
    val fileIndex: Int,
    val chunkIndex: Int
) {
    fun encode(): String = "$fileIndex:$chunkIndex"

    companion object {
        fun decode(raw: String): ChunkRef? {
            val parts = raw.trim().split(':')
            if (parts.size != 2) return null
            val fileIdx = parts[0].toIntOrNull() ?: return null
            val chunkIdx = parts[1].toIntOrNull() ?: return null
            return ChunkRef(fileIdx, chunkIdx)
        }

        fun decodeSet(encoded: String): Set<ChunkRef> =
            if (encoded.isBlank()) {
                emptySet()
            } else {
                encoded.split(',').mapNotNull(::decode).toSet()
            }

        fun encodeSet(refs: Collection<ChunkRef>): String =
            refs.sortedWith(compareBy<ChunkRef> { it.fileIndex }.thenBy { it.chunkIndex })
                .joinToString(",") { it.encode() }
    }
}
