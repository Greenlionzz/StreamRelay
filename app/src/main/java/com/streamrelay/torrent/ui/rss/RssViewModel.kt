package com.streamrelay.torrent.ui.rss

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamrelay.torrent.core.rss.RssRepository
import com.streamrelay.torrent.core.sources.AudiobookBaySource
import com.streamrelay.torrent.core.sources.SourceResult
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
    val resolvingItemId: String? = null,
    val message: String? = null
)

class RssViewModel(
    private val rssRepository: RssRepository,
    private val audiobookDao: AudiobookDao,
    private val abbSource: AudiobookBaySource
) : ViewModel() {

    private val refreshing = MutableStateFlow(false)
    private val resolvingId = MutableStateFlow<String?>(null)
    private val feedback = MutableStateFlow<String?>(null)

    val state: StateFlow<RssUiState> = combine(
        rssRepository.feeds,
        rssRepository.items,
        refreshing,
        resolvingId,
        feedback
    ) { feeds, items, isRefreshing, resolving, msg ->
        RssUiState(
            feeds = feeds,
            items = items,
            isRefreshing = isRefreshing,
            resolvingItemId = resolving,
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

    /** Resolves a direct magnet link (inline or from an ABB `/abss/...` detail page), falling back to search if needed. */
    fun transferItem(
        item: RssItemEntity,
        onMagnetReady: (String) -> Unit,
        onFallbackSearch: () -> Unit
    ) {
        val inline = item.magnetUri
        if (!inline.isNullOrBlank()) {
            markRead(item.id)
            onMagnetReady(inline)
            return
        }
        val detailLink = item.link
        if (!detailLink.isNullOrBlank() && item.isAbbDetailLink) {
            resolvingId.value = item.id
            viewModelScope.launch {
                runCatching {
                    abbSource.resolveMagnet(
                        SourceResult(
                            sourceId = AudiobookBaySource.ID,
                            sourceName = "AudioBookBay",
                            title = item.title,
                            detailUrl = detailLink,
                            coverUrl = item.coverUrl
                        )
                    )
                }.onSuccess { magnet ->
                    resolvingId.value = null
                    markRead(item.id)
                    onMagnetReady(magnet)
                }.onFailure { err ->
                    resolvingId.value = null
                    feedback.value = "Direct magnet failed (${err.message ?: "error"}) — searching mirrors"
                    onFallbackSearch()
                }
            }
            return
        }
        onFallbackSearch()
    }

    fun saveToWantToRead(item: RssItemEntity) {
        viewModelScope.launch {
            val inserted = audiobookDao.insertIfAbsent(
                AudiobookEntity(
                    id = "rss:${item.id}",
                    title = item.title,
                    author = item.author.orEmpty(),
                    coverUrl = item.coverUrl,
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
