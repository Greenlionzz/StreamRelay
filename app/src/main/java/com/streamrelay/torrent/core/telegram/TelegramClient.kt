package com.streamrelay.torrent.core.telegram

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Platform-clean Telegram client boundary (no TDLib types leak). */
interface TelegramClient {
    val authState: StateFlow<TelegramAuthState>

    suspend fun start(credentials: TelegramCredentials)
    suspend fun submitPhoneNumber(phone: String)
    suspend fun submitCode(code: String)
    suspend fun submitPassword(password: String)
    suspend fun logout()

    suspend fun getLimits(): TelegramLimits
    suspend fun listPrivateChannels(): List<StorageChannel>
    suspend fun createPrivateChannel(title: String): StorageChannel

    fun uploadDocument(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String
    ): Flow<TelegramUploadEvent>

    suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument?
    suspend fun deleteMessages(chatId: Long, messageIds: List<Long>)
    suspend fun deleteMessagesOrThrow(chatId: Long, messageIds: List<Long>) {
        deleteMessages(chatId, messageIds)
    }

    suspend fun fetchDocuments(
        chatId: Long,
        fromMessageId: Long = 0L,
        limit: Int = 100
    ): TelegramMessagePage = TelegramMessagePage(emptyList(), 0L)

    suspend fun resolveFile(remoteFileId: String): TelegramFileInfo? = null
    suspend fun resolveFileOrThrow(remoteFileId: String): TelegramFileInfo =
        resolveFile(remoteFileId) ?: throw java.io.IOException("Could not resolve Telegram file $remoteFileId")
    suspend fun getFileInfo(fileId: Int): TelegramFileInfo? = null
    suspend fun requestFileRange(fileId: Int, offset: Long, limit: Long): TelegramFileInfo? = null
    suspend fun requestFileRangeOrThrow(fileId: Int, offset: Long, limit: Long): TelegramFileInfo? =
        requestFileRange(fileId, offset, limit)
    suspend fun readFilePart(fileId: Int, offset: Long, count: Long): ByteArray = ByteArray(0)
    suspend fun cancelFileDownload(fileId: Int) = Unit
    suspend fun invalidateLocalFileCache(fileId: Int) = Unit
    fun fileUpdates(fileId: Int): Flow<TelegramFileInfo> = kotlinx.coroutines.flow.emptyFlow()
}

