package com.streamrelay.torrent.ui.rss

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamrelay.torrent.core.rss.RssRepository
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.RssFeedEntity
import com.streamrelay.torrent.data.local.RssItemEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RssUiState(
    val feeds: List<RssFeedEntity> = emptyList(),
    val items: List<RssItemEntity> = emptyList(),
    val isRefreshing: Boolean = false,
    val message: String? = null
)

class RssViewModel(
    private val rssRepository: RssRepository,
    private val audiobookDao: AudiobookDao
) : ViewModel() {

    private val refreshing = MutableStateFlow(false)
    private val feedback = MutableStateFlow<String?>(null)

    val state: StateFlow<RssUiState> = combine(
        rssRepository.feeds,
        rssRepository.items,
        refreshing,
        feedback
    ) { feeds, items, isRefreshing, msg ->
        RssUiState(
            feeds = feeds,
            items = items,
            isRefreshing = isRefreshing,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RssUiState())

    fun addFeed(url: String) {
        viewModelScope.launch {
            refreshing.value = true
            runCatching {
                rssRepository.addFeed(url)
            }.onSuccess { feed ->
                feedback.value = if (feed.lastError != null) {
                    "Added feed (${feed.lastError})"
                } else {
                    "Added \"${feed.title}\""
                }
            }.onFailure { err ->
                feedback.value = err.message ?: "Could not add feed"
            }
            refreshing.value = false
        }
    }

    fun deleteFeed(feedId: String) {
        viewModelScope.launch {
            rssRepository.deleteFeed(feedId)
        }
    }

    fun refreshAll() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            val errors = rssRepository.refreshAll()
            feedback.value = if (errors.isEmpty()) {
                "Feeds refreshed"
            } else {
                "Refresh errors: ${errors.joinToString("; ")}"
            }
            refreshing.value = false
        }
    }

    fun saveToWantToRead(item: RssItemEntity) {
        viewModelScope.launch {
            val inserted = audiobookDao.insertIfAbsent(
                AudiobookEntity(
                    id = "rss:${item.id}",
                    title = item.title,
                    summary = item.summary,
                    shelf = AudiobookEntity.SHELF_WANT_TO_READ,
                    addedAt = System.currentTimeMillis()
                )
            )
            rssRepository.markRead(item.id)
            feedback.value = if (inserted != -1L) {
                "Saved \"${item.title}\" to Want to Read"
            } else {
                "Already in Library"
            }
        }
    }

    fun markRead(itemId: String) {
        viewModelScope.launch { rssRepository.markRead(itemId) }
    }

    fun consumeMessage() {
        feedback.value = null
    }
}
