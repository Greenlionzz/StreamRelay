package com.streamrelay.torrent.core.telegram

/** Clean Telegram domain models — no TDLib types cross this boundary. */
data class TelegramCredentials(
    val apiId: Int,
    val apiHash: String
)

data class TelegramLimits(
    val maxFileBytes: Long,
    val maxCaptionLength: Int
) {
    companion object {
        private const val MAX_PART_BYTES = 512L * 1024L
        private const val MAX_PARTS = 4000L
        private const val MAX_PARTS_PREMIUM = 8000L

        val REGULAR = TelegramLimits(MAX_PARTS * MAX_PART_BYTES, 1024)
        val PREMIUM = TelegramLimits(MAX_PARTS_PREMIUM * MAX_PART_BYTES, 2048)

        fun forPremium(isPremium: Boolean): TelegramLimits = if (isPremium) PREMIUM else REGULAR
    }
}

sealed interface TelegramAuthState {
    data object Uninitialized : TelegramAuthState
    data object WaitingForPhone : TelegramAuthState
    data object WaitingForCode : TelegramAuthState
    data class WaitingForPassword(val hint: String?) : TelegramAuthState
    data object Ready : TelegramAuthState
    data object LoggingOut : TelegramAuthState
    data class Error(val message: String) : TelegramAuthState
}

data class StorageChannel(
    val chatId: Long,
    val title: String
)

data class RemoteDocument(
    val chatId: Long,
    val messageId: Long,
    val remoteFileId: String,
    val uniqueFileId: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val caption: String
)

sealed interface TelegramUploadEvent {
    data class Started(val temporaryMessageId: Long) : TelegramUploadEvent
    data class Progress(val transferredBytes: Long, val totalBytes: Long) : TelegramUploadEvent
    data class Completed(val document: RemoteDocument) : TelegramUploadEvent
}

data class TelegramFileInfo(
    val fileId: Int,
    val size: Long,
    val expectedSize: Long,
    val localPath: String,
    val isDownloadingCompleted: Boolean,
    val downloadOffset: Long,
    val downloadedPrefixSize: Long
) {
    val effectiveSize: Long
        get() = if (size > 0L) size else expectedSize

    fun hasRange(offset: Long, length: Long): Boolean {
        if (length <= 0L) return true
        if (isDownloadingCompleted) return true
        val availableEnd = downloadOffset + downloadedPrefixSize
        return offset >= downloadOffset && offset + length <= availableEnd
    }

    fun availableBytesFrom(offset: Long): Long {
        if (isDownloadingCompleted) return (effectiveSize - offset).coerceAtLeast(0L)
        if (offset < downloadOffset) return 0L
        val availableEnd = downloadOffset + downloadedPrefixSize
        return (availableEnd - offset).coerceAtLeast(0L)
    }
}

data class TelegramMessagePage(
    val documents: List<RemoteDocument>,
    val nextFromMessageId: Long
)

