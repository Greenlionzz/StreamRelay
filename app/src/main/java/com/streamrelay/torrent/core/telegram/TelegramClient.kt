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
}
