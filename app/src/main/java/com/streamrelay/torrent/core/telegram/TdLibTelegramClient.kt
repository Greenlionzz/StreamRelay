package com.streamrelay.torrent.core.telegram

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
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

    private val _authState = MutableStateFlow<TelegramAuthState>(TelegramAuthState.Uninitialized)
    override val authState: StateFlow<TelegramAuthState> = _authState.asStateFlow()

    @Volatile
    private var client: Client? = null

    @Volatile
    private var pendingCredentials: TelegramCredentials? = null

    private val uploadListeners = ConcurrentHashMap<Long, (UploadUpdate) -> Unit>()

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
        trySend(TelegramUploadEvent.Started(tempMsgId))

        val docSize = file.length()
        val listener: (UploadUpdate) -> Unit = { update ->
            when (update) {
                is UploadUpdate.Progress -> {
                    trySend(TelegramUploadEvent.Progress(update.uploaded, update.total.coerceAtLeast(docSize)))
                }

                is UploadUpdate.Sent -> {
                    val doc = extractDocument(update.message)
                    if (doc != null) {
                        trySend(TelegramUploadEvent.Completed(doc))
                        close()
                    } else {
                        close(IllegalStateException("Sent message did not contain a document"))
                    }
                }

                is UploadUpdate.Failed -> {
                    close(IllegalStateException(update.error))
                }
            }
        }

        uploadListeners[tempMsgId] = listener

        awaitClose {
            uploadListeners.remove(tempMsgId)
        }
    }

    override suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument? = runCatching {
        val msg = send(TdApi.GetMessage(chatId, messageId)) as? TdApi.Message ?: return null
        extractDocument(msg)
    }.getOrNull()

    override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) {
        if (messageIds.isEmpty()) return
        runCatching {
            send(TdApi.DeleteMessages(chatId, messageIds.toLongArray(), true))
        }
    }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> handleAuthState(obj.authorizationState)

            is TdApi.UpdateMessageSendSucceeded -> {
                val oldId = obj.oldMessageId
                uploadListeners.remove(oldId)?.invoke(UploadUpdate.Sent(obj.message))
            }

            is TdApi.UpdateMessageSendFailed -> {
                val oldId = obj.oldMessageId
                uploadListeners.remove(oldId)?.invoke(
                    UploadUpdate.Failed(obj.error?.message ?: "Upload failed")
                )
            }

            is TdApi.UpdateFile -> {
                val remote = obj.file.remote ?: return
                if (remote.isUploadingActive && remote.uploadedSize > 0) {
                    val total = obj.file.expectedSize.coerceAtLeast(obj.file.size)
                    uploadListeners.values.forEach {
                        it(UploadUpdate.Progress(remote.uploadedSize, total))
                    }
                }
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
                    applicationVersion = "1.0.0"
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
                    Log.w(TAG, "TDLib error ${result.code}: ${result.message}")
                    cont.resumeWithException(IllegalStateException("${result.code}: ${result.message}"))
                } else {
                    cont.resume(result)
                }
            }
        }

    private fun extractDocument(message: TdApi.Message): RemoteDocument? {
        val content = message.content as? TdApi.MessageDocument ?: return null
        val doc = content.document
        return RemoteDocument(
            chatId = message.chatId,
            messageId = message.id,
            remoteFileId = doc.document.remote.id,
            uniqueFileId = doc.document.remote.uniqueId,
            fileName = doc.fileName,
            mimeType = doc.mimeType,
            sizeBytes = doc.document.size,
            caption = content.caption?.text.orEmpty()
        )
    }

    private companion object {
        const val TAG = "TdLibTelegramClient"
    }
}
