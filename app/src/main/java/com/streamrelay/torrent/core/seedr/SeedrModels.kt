package com.streamrelay.torrent.core.seedr

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val SEEDR_FREE_LIMIT_BYTES = 2L * 1024L * 1024L * 1024L

data class SeedrDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val intervalSeconds: Int = 5,
    val expiresInSeconds: Int = 1800
)

sealed interface SeedrTokenPollResult {
    data class Authorized(
        val accessToken: String,
        val refreshToken: String = ""
    ) : SeedrTokenPollResult

    data object Pending : SeedrTokenPollResult
    data class Error(
        val message: String,
        val isTerminal: Boolean = false
    ) : SeedrTokenPollResult
}

data class SeedrAddResult(
    val torrentId: Long?,
    val title: String,
    val infoHash: String?,
    val error: String? = null
)

data class SeedrTorrentItem(
    val id: Long,
    val name: String,
    val sizeBytes: Long,
    val progressPercent: Double,
    val hash: String?,
    val warnings: String = ""
)

data class SeedrFolderItem(
    val id: Long,
    val name: String,
    val sizeBytes: Long
)

data class SeedrFileItem(
    val id: Long,
    val folderId: Long,
    val name: String,
    val relativePath: String,
    val sizeBytes: Long
)

data class SeedrFolderContents(
    val folderId: Long,
    val name: String,
    val spaceMaxBytes: Long,
    val spaceUsedBytes: Long,
    val torrents: List<SeedrTorrentItem>,
    val folders: List<SeedrFolderItem>,
    val files: List<SeedrFileItem>
) {
    val availableBytes: Long
        get() = (spaceMaxBytes - spaceUsedBytes).coerceAtLeast(0L)
}

@Serializable
data class SeedrDeleteEntry(
    val type: String,
    val id: Long
)
