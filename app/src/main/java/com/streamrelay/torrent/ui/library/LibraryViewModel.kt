package com.streamrelay.torrent.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamrelay.torrent.core.player.AudioTrack
import com.streamrelay.torrent.core.player.AudioTrackCodec
import com.streamrelay.torrent.core.player.ChannelLibrarySync
import com.streamrelay.torrent.core.player.PlayerController
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkDao
import com.streamrelay.torrent.data.local.BookmarkEntity
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryShelfTab(val label: String) {
    NOW_PLAYING("Now Playing"),
    WANT_TO_READ("Want to Read"),
    CHANNEL("Channel"),
    FINISHED("Finished"),
    BOOKMARKS("Bookmarks")
}

data class LibraryUiState(
    val allBooks: List<AudiobookEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val playerState: PlayerState = PlayerState(),
    val isSyncing: Boolean = false,
    val statusMessage: String? = null
) {
    val nowPlayingBooks: List<AudiobookEntity>
        get() = allBooks.filter { it.shelf == AudiobookEntity.SHELF_NOW_PLAYING }

    val wantToReadBooks: List<AudiobookEntity>
        get() = allBooks.filter { it.shelf == AudiobookEntity.SHELF_WANT_TO_READ }

    val channelBooks: List<AudiobookEntity>
        get() = allBooks.filter { it.shelf == AudiobookEntity.SHELF_CHANNEL }

    val finishedBooks: List<AudiobookEntity>
        get() = allBooks.filter { it.shelf == AudiobookEntity.SHELF_FINISHED }

    val booksById: Map<String, AudiobookEntity>
        get() = allBooks.associateBy { it.id }
}

class LibraryViewModel(
    private val audiobookDao: AudiobookDao,
    private val bookmarkDao: BookmarkDao,
    private val channelLibrarySync: ChannelLibrarySync,
    private val playerController: PlayerController,
    private val appPreferences: AppPreferences
) : ViewModel() {

    private val syncing = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<LibraryUiState> = combine(
        audiobookDao.observeAll(),
        bookmarkDao.observeAll(),
        playerController.state,
        syncing,
        message
    ) { books, marks, player, isSyncing, msg ->
        LibraryUiState(
            allBooks = books,
            bookmarks = marks,
            playerState = player,
            isSyncing = isSyncing,
            statusMessage = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun syncChannel() {
        if (syncing.value) return
        viewModelScope.launch {
            val chatId = appPreferences.prefs.first().defaultChatId
            if (chatId == null) {
                message.value = "Select a default Telegram channel in Settings first."
                return@launch
            }
            syncing.value = true
            runCatching {
                channelLibrarySync.syncChannel(chatId)
            }.onSuccess { res ->
                message.value = "Synced: ${res.discoveredBooks} new, ${res.updatedBooks} updated (${res.scannedMessages} msgs)"
            }.onFailure { err ->
                message.value = "Sync failed: ${err.message ?: "unknown error"}"
            }
            syncing.value = false
        }
    }

    fun playBook(book: AudiobookEntity, trackIndex: Int? = null, positionMs: Long? = null) {
        playerController.playBook(book, trackIndex, positionMs)
    }

    fun togglePlayPause() = playerController.togglePlayPause()
    fun stopAndClosePlayer() = playerController.stopAndClose()
    fun seekTo(positionMs: Long) = playerController.seekTo(positionMs)
    fun skipBy(deltaMs: Long) = playerController.skipBy(deltaMs)
    fun nextTrack() = playerController.nextTrack()
    fun previousTrack() = playerController.previousTrack()
    fun setSpeed(speed: Float) = playerController.setSpeed(speed)
    fun setSleepTimer(minutes: Int) = playerController.setSleepTimer(minutes)
    fun toggleSkipSilence() = playerController.toggleSkipSilence()
    fun toggleVolumeBoost() = playerController.toggleVolumeBoost()

    fun moveShelf(bookId: String, shelf: String) {
        viewModelScope.launch {
            val finishedAt = if (shelf == AudiobookEntity.SHELF_FINISHED) System.currentTimeMillis() else null
            audiobookDao.updateShelf(bookId, shelf, finishedAt)
        }
    }

    fun deleteBook(bookId: String) {
        viewModelScope.launch {
            audiobookDao.deleteById(bookId)
        }
    }

    fun deleteBookFromChannel(book: AudiobookEntity) {
        if (syncing.value) return
        viewModelScope.launch {
            val fallbackChatId = appPreferences.prefs.first().defaultChatId
            if (playerController.state.value.currentBookId == book.id) {
                playerController.pause()
            }
            syncing.value = true
            runCatching {
                channelLibrarySync.deleteBookFromChannel(book, fallbackChatId = fallbackChatId)
            }.onSuccess { deletedCount ->
                message.value = "Deleted \"${book.title}\" and $deletedCount part${if (deletedCount == 1) "" else "s"} from channel"
            }.onFailure { err ->
                message.value = "Channel delete failed: ${err.message ?: "unknown error"}"
            }
            syncing.value = false
        }
    }

    fun addBookmark(label: String, note: String) {
        val ps = playerController.state.value
        val bookId = ps.currentBookId ?: return
        viewModelScope.launch {
            val entity = BookmarkEntity(
                id = UUID.randomUUID().toString(),
                audiobookId = bookId,
                trackIndex = ps.currentTrackIndex,
                positionMs = ps.positionMs,
                label = label.trim().ifBlank { "Bookmark" },
                note = note.trim().takeIf { it.isNotBlank() },
                createdAt = System.currentTimeMillis()
            )
            bookmarkDao.upsert(entity)
            message.value = "Bookmark saved at ${formatTimestamp(ps.positionMs)}"
        }
    }

    fun jumpToBookmark(bookmark: BookmarkEntity) {
        val book = state.value.booksById[bookmark.audiobookId] ?: return
        playerController.playBook(book, trackIndex = bookmark.trackIndex, positionMs = bookmark.positionMs)
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch {
            bookmarkDao.deleteById(id)
        }
    }

    fun tracksFor(book: AudiobookEntity): List<AudioTrack> =
        AudioTrackCodec.decode(book.tracksJson)

    fun consumeMessage() {
        message.value = null
        playerController.clearError()
    }
}

fun formatTimestamp(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
