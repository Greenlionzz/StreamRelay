package com.streamrelay.torrent.core.telegram

import android.content.Context
import android.os.Build
import com.streamrelay.torrent.core.logging.CrashLogger
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Android TDLib implementation of [TelegramClient].
 * All `org.drinkless.tdlib.*` types stay strictly inside this class.
 */
class TdLibTelegramClient(
    private val context: Context
) : TelegramClient {

    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _authState = MutableStateFlow<TelegramAuthState>(TelegramAuthState.Uninitialized)
    override val authState: StateFlow<TelegramAuthState> = _authState.asStateFlow()

    @Volatile
    private var client: Client? = null

    @Volatile
    private var pendingCredentials: TelegramCredentials? = null

    private data class UploadEntry(
        val chatId: Long,
        val fileId: Int,
        val callback: (UploadUpdate) -> Unit
    )

    private val uploadListeners = ConcurrentHashMap<Long, UploadEntry>()
    private val fileIdToMessageId = ConcurrentHashMap<Int, Long>()
    private val fileUpdateFlow = MutableSharedFlow<TelegramFileInfo>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private sealed interface UploadUpdate {
        data class Progress(val uploaded: Long, val total: Long) : UploadUpdate
        data class Sent(val message: TdApi.Message) : UploadUpdate
        data class Failed(val error: String) : UploadUpdate
    }

    override suspend fun start(credentials: TelegramCredentials) {
        pendingCredentials = credentials
        if (client != null) {
            return
        }
        Client.execute(TdApi.SetLogVerbosityLevel(1))
        client = Client.create(::handleUpdate, null, null)
    }

    override suspend fun submitPhoneNumber(phone: String) {
        send(TdApi.SetAuthenticationPhoneNumber(phone.trim(), null))
    }

    override suspend fun submitCode(code: String) {
        send(TdApi.CheckAuthenticationCode(code.trim()))
    }

    override suspend fun submitPassword(password: String) {
        send(TdApi.CheckAuthenticationPassword(password))
    }

    override suspend fun logout() {
        send(TdApi.LogOut())
    }

    override suspend fun getLimits(): TelegramLimits = runCatching {
        val me = send(TdApi.GetMe()) as? TdApi.User
        TelegramLimits.forPremium(me?.isPremium == true)
    }.getOrDefault(TelegramLimits.REGULAR)

    override suspend fun listPrivateChannels(): List<StorageChannel> {
        val chatList = send(TdApi.GetChats(TdApi.ChatListMain(), 100)) as? TdApi.Chats
            ?: return emptyList()
        val result = mutableListOf<StorageChannel>()
        for (chatId in chatList.chatIds) {
            val chat = runCatching { send(TdApi.GetChat(chatId)) as? TdApi.Chat }.getOrNull() ?: continue
            val type = chat.type
            if (type is TdApi.ChatTypeSupergroup && type.isChannel) {
                val supergroup = runCatching {
                    send(TdApi.GetSupergroup(type.supergroupId)) as? TdApi.Supergroup
                }.getOrNull()
                val isPrivate = supergroup?.usernames == null
                if (isPrivate) {
                    result += StorageChannel(chatId = chat.id, title = chat.title)
                }
            }
        }
        return result
    }

    override suspend fun createPrivateChannel(title: String): StorageChannel {
        val chat = send(
            TdApi.CreateNewSupergroupChat(
                title.trim().ifBlank { "StreamRelay Channel" },
                false,
                true,
                "StreamRelay torrent upload storage",
                null,
                0,
                false
            )
        ) as TdApi.Chat
        return StorageChannel(chatId = chat.id, title = chat.title)
    }

    override fun uploadDocument(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String
    ): Flow<TelegramUploadEvent> = callbackFlow {
        val file = File(localPath)
        val inputFile = TdApi.InputFileLocal(file.absolutePath)
        val formattedCaption = TdApi.FormattedText(caption, emptyArray())
        val content = TdApi.InputMessageDocument(inputFile, null, true, formattedCaption)

        val sentMessage = send(
            TdApi.SendMessage(
                chatId,
                null,
                null,
                null,
                null,
                content
            )
        ) as TdApi.Message

        val tempMsgId = sentMessage.id
        val tdFileId = (sentMessage.content as? TdApi.MessageDocument)?.document?.document?.id ?: -1
        val completed = AtomicBoolean(false)
        trySend(TelegramUploadEvent.Started(tempMsgId))

        val docSize = file.length()
        val entry = UploadEntry(chatId, tdFileId) { update ->
            when (update) {
                is UploadUpdate.Progress -> {
                    trySend(
                        TelegramUploadEvent.Progress(
                            update.uploaded,
                            update.total.coerceAtLeast(docSize)
                        )
                    )
                }

                is UploadUpdate.Sent -> {
                    completed.set(true)
                    val doc = extractDocument(update.message)
                    if (doc != null) {
                        trySend(TelegramUploadEvent.Completed(doc))
                        close()
                    } else {
                        close(IllegalStateException("Sent message did not contain a document"))
                    }
                }

                is UploadUpdate.Failed -> {
                    completed.set(true)
                    close(IllegalStateException(update.error))
                }
            }
        }

        uploadListeners[tempMsgId] = entry
        if (tdFileId != -1) {
            fileIdToMessageId[tdFileId] = tempMsgId
        }

        awaitClose {
            uploadListeners.remove(tempMsgId)
            if (tdFileId != -1) {
                fileIdToMessageId.remove(tdFileId, tempMsgId)
            }
            // Delete pending message so TDLib aborts the orphaned background upload.
            if (!completed.get()) {
                cleanupScope.launch {
                    runCatching {
                        send(TdApi.DeleteMessages(chatId, longArrayOf(tempMsgId), true))
                    }
                }
            }
        }
    }

    override suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument? = runCatching {
        val msg = send(TdApi.GetMessage(chatId, messageId)) as? TdApi.Message ?: return null
        extractDocument(msg)
    }.getOrNull()

    override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) {
        if (messageIds.isEmpty()) return
        runCatching {
            deleteMessagesOrThrow(chatId, messageIds)
        }.onFailure {
            CrashLogger.error(TAG, "deleteMessages failed for chatId=$chatId", it)
        }
    }

    override suspend fun deleteMessagesOrThrow(chatId: Long, messageIds: List<Long>) {
        if (messageIds.isEmpty()) return
        send(TdApi.DeleteMessages(chatId, messageIds.toLongArray(), true))
    }

    override suspend fun fetchDocuments(
        chatId: Long,
        fromMessageId: Long,
        limit: Int
    ): TelegramMessagePage {
        val result = send(
            TdApi.GetChatHistory(chatId, fromMessageId, 0, limit.coerceIn(1, 100), false)
        ) as? TdApi.Messages ?: return TelegramMessagePage(emptyList(), 0L)
        val messages = result.messages ?: emptyArray()
        val docs = messages.mapNotNull { extractDocument(it) }
        val nextId = messages.lastOrNull()?.id ?: 0L
        return TelegramMessagePage(documents = docs, nextFromMessageId = if (messages.isEmpty()) 0L else nextId)
    }

    override suspend fun resolveFile(remoteFileId: String): TelegramFileInfo? =
        runCatching { resolveFileOrThrow(remoteFileId) }.getOrNull()

    override suspend fun resolveFileOrThrow(remoteFileId: String): TelegramFileInfo {
        val firstErr: Throwable = try {
            val file = send(TdApi.GetRemoteFile(remoteFileId, null)) as? TdApi.File
            if (file != null) return file.toTelegramFileInfo()
            IllegalStateException("Empty response from GetRemoteFile")
        } catch (t: Throwable) {
            t
        }
        return try {
            val file = send(TdApi.GetRemoteFile(remoteFileId, TdApi.FileTypeDocument())) as? TdApi.File
                ?: throw IllegalStateException("Empty response from GetRemoteFile(Document)")
            file.toTelegramFileInfo()
        } catch (secondErr: Throwable) {
            throw java.io.IOException(
                "Telegram file lookup failed: ${secondErr.message ?: firstErr.message ?: "unknown"}",
                secondErr
            )
        }
    }

    override suspend fun getFileInfo(fileId: Int): TelegramFileInfo? = runCatching {
        val file = send(TdApi.GetFile(fileId)) as? TdApi.File ?: return null
        file.toTelegramFileInfo()
    }.getOrNull()

    override suspend fun requestFileRange(fileId: Int, offset: Long, limit: Long): TelegramFileInfo? =
        runCatching { requestFileRangeOrThrow(fileId, offset, limit) }.getOrNull()

    override suspend fun requestFileRangeOrThrow(fileId: Int, offset: Long, limit: Long): TelegramFileInfo? {
        val safeOffset = offset.coerceAtLeast(0L)
        val safeLimit = limit.coerceAtLeast(0L)
        val file = try {
            send(TdApi.DownloadFile(fileId, STREAM_PRIORITY, safeOffset, safeLimit, false)) as? TdApi.File
        } catch (e: Exception) {
            if (!isStaleCacheError(e.message)) throw e
            invalidateLocalFileCache(fileId)
            send(TdApi.DownloadFile(fileId, STREAM_PRIORITY, safeOffset, safeLimit, false)) as? TdApi.File
        } ?: return null
        return file.toTelegramFileInfo()
    }

    override suspend fun readFilePart(fileId: Int, offset: Long, count: Long): ByteArray {
        val data = send(
            TdApi.ReadFilePart(fileId, offset.coerceAtLeast(0L), count.coerceAtLeast(0L))
        ) as? TdApi.Data ?: return ByteArray(0)
        return data.data ?: ByteArray(0)
    }

    override suspend fun cancelFileDownload(fileId: Int) {
        runCatching {
            send(TdApi.CancelDownloadFile(fileId, false))
        }
    }

    override suspend fun invalidateLocalFileCache(fileId: Int) {
        runCatching {
            send(TdApi.DeleteFile(fileId))
            CrashLogger.info(TAG, "Cleared stale TDLib local file cache for fileId=$fileId")
        }
    }

    override fun fileUpdates(fileId: Int): Flow<TelegramFileInfo> =
        fileUpdateFlow.filter { it.fileId == fileId }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> handleAuthState(obj.authorizationState)

            is TdApi.UpdateMessageSendSucceeded -> {
                val entry = uploadListeners.remove(obj.oldMessageId)
                if (entry != null) {
                    if (entry.fileId != -1) {
                        fileIdToMessageId.remove(entry.fileId, obj.oldMessageId)
                    }
                    entry.callback(UploadUpdate.Sent(obj.message))
                }
            }

            is TdApi.UpdateMessageSendFailed -> {
                val entry = uploadListeners.remove(obj.oldMessageId)
                if (entry != null) {
                    if (entry.fileId != -1) {
                        fileIdToMessageId.remove(entry.fileId, obj.oldMessageId)
                    }
                    val msg = obj.error?.message ?: "Upload failed"
                    CrashLogger.error(TAG, "TDLib upload failed (code=${obj.error?.code}): $msg")
                    entry.callback(UploadUpdate.Failed(msg))
                }
            }

            is TdApi.UpdateFile -> {
                val file = obj.file ?: return
                fileUpdateFlow.tryEmit(file.toTelegramFileInfo())
                val remote = file.remote ?: return
                if (!remote.isUploadingActive || remote.uploadedSize <= 0) return

                // Route progress strictly to the owning message instead of broadcasting to all uploads.
                val msgId = fileIdToMessageId[file.id] ?: return
                val entry = uploadListeners[msgId] ?: return
                val total = file.expectedSize.coerceAtLeast(file.size)
                entry.callback(UploadUpdate.Progress(remote.uploadedSize, total))
            }
        }
    }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val creds = pendingCredentials ?: return
                val dbDir = File(context.filesDir, "tdlib/db").apply { mkdirs() }
                val filesDir = File(context.filesDir, "tdlib/files").apply { mkdirs() }
                val params = TdApi.SetTdlibParameters().apply {
                    databaseDirectory = dbDir.absolutePath
                    filesDirectory = filesDir.absolutePath
                    useFileDatabase = true
                    useChatInfoDatabase = true
                    useMessageDatabase = true
                    useSecretChats = false
                    apiId = creds.apiId
                    apiHash = creds.apiHash
                    systemLanguageCode = "en"
                    deviceModel = Build.MODEL ?: "Android"
                    systemVersion = Build.VERSION.RELEASE ?: "Android"
                    applicationVersion = "2.0.0"
                }
                client?.send(params) { res ->
                    if (res is TdApi.Error) {
                        _authState.value = TelegramAuthState.Error(res.message)
                    }
                }
            }

            is TdApi.AuthorizationStateWaitPhoneNumber ->
                _authState.value = TelegramAuthState.WaitingForPhone

            is TdApi.AuthorizationStateWaitCode ->
                _authState.value = TelegramAuthState.WaitingForCode

            is TdApi.AuthorizationStateWaitPassword ->
                _authState.value = TelegramAuthState.WaitingForPassword(state.passwordHint)

            is TdApi.AuthorizationStateReady ->
                _authState.value = TelegramAuthState.Ready

            is TdApi.AuthorizationStateLoggingOut ->
                _authState.value = TelegramAuthState.LoggingOut

            is TdApi.AuthorizationStateClosed -> {
                client = null
                _authState.value = TelegramAuthState.Uninitialized
            }

            else -> Unit
        }
    }

    private suspend fun send(function: TdApi.Function<*>): TdApi.Object =
        suspendCancellableCoroutine { cont ->
            val c = client ?: run {
                cont.resumeWithException(IllegalStateException("TDLib client not started"))
                return@suspendCancellableCoroutine
            }
            c.send(function) { result ->
                if (!cont.isActive) return@send
                if (result is TdApi.Error) {
                    CrashLogger.error(TAG, "TDLib error ${result.code}: ${result.message}")
                    cont.resumeWithException(IllegalStateException("${result.code}: ${result.message}"))
                } else {
                    cont.resume(result)
                }
            }
        }

    private fun extractDocument(message: TdApi.Message): RemoteDocument? = when (val content = message.content) {
        is TdApi.MessageDocument -> {
            val doc = content.document
            RemoteDocument(
                chatId = message.chatId,
                messageId = message.id,
                remoteFileId = doc.document.remote.id,
                uniqueFileId = doc.document.remote.uniqueId,
                fileName = doc.fileName,
                mimeType = doc.mimeType,
                sizeBytes = doc.document.size.takeIf { it > 0L } ?: doc.document.expectedSize,
                caption = content.caption?.text.orEmpty()
            )
        }

        is TdApi.MessageAudio -> {
            val audio = content.audio
            val fallbackName = audio.fileName.ifBlank {
                listOfNotNull(audio.performer.takeIf { it.isNotBlank() }, audio.title.takeIf { it.isNotBlank() })
                    .joinToString(" - ")
                    .ifBlank { "audio_${message.id}.mp3" }
            }
            RemoteDocument(
                chatId = message.chatId,
                messageId = message.id,
                remoteFileId = audio.audio.remote.id,
                uniqueFileId = audio.audio.remote.uniqueId,
                fileName = fallbackName,
                mimeType = audio.mimeType.ifBlank { "audio/mpeg" },
                sizeBytes = audio.audio.size.takeIf { it > 0L } ?: audio.audio.expectedSize,
                caption = content.caption?.text.orEmpty()
            )
        }

        else -> null
    }

    private fun TdApi.File.toTelegramFileInfo(): TelegramFileInfo {
        val path = local?.path.orEmpty()
        val existsOnDisk = path.isNotEmpty() && File(path).exists()
        return TelegramFileInfo(
            fileId = id,
            size = size,
            expectedSize = expectedSize,
            localPath = if (existsOnDisk) path else "",
            isDownloadingCompleted = existsOnDisk && local?.isDownloadingCompleted == true,
            downloadOffset = if (existsOnDisk) (local?.downloadOffset ?: 0L) else 0L,
            downloadedPrefixSize = if (existsOnDisk) (local?.downloadedPrefixSize ?: 0L) else 0L
        )
    }

    private companion object {
        const val TAG = "TdLibTelegramClient"
        const val STREAM_PRIORITY = 32

        fun isStaleCacheError(message: String?): Boolean {
            val m = message?.lowercase().orEmpty()
            return m.contains("not in cache") || m.contains("can't open") || m.contains("no such file")
        }
    }
}
