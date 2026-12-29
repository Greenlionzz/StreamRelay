package com.streamrelay.torrent.ui.rss

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamrelay.torrent.core.player.PlayerController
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
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = true,
    val resolvingItemId: String? = null,
    val message: String? = null
)

class RssViewModel(
    private val rssRepository: RssRepository,
    private val audiobookDao: AudiobookDao,
    private val abbSource: AudiobookBaySource,
    private val playerController: PlayerController
) : ViewModel() {

    private val refreshing = MutableStateFlow(false)
    private val loadingMore = MutableStateFlow(false)
    private val canLoadMore = MutableStateFlow(true)
    private val resolvingId = MutableStateFlow<String?>(null)
    private val feedback = MutableStateFlow<String?>(null)
    private val nextPageByFeed = mutableMapOf<String, Int>()

    private data class LoadingFlags(
        val refreshing: Boolean,
        val loadingMore: Boolean,
        val canLoadMore: Boolean
    )

    private val flagsFlow = combine(refreshing, loadingMore, canLoadMore) { r, lm, more ->
        LoadingFlags(r, lm, more)
    }

    val state: StateFlow<RssUiState> = combine(
        rssRepository.feeds,
        rssRepository.items,
        flagsFlow,
        resolvingId,
        feedback
    ) { feeds, items, flags, resolving, msg ->
        RssUiState(
            feeds = feeds,
            items = items,
            isRefreshing = flags.refreshing,
            isLoadingMore = flags.loadingMore,
            canLoadMore = flags.canLoadMore && feeds.isNotEmpty(),
            resolvingItemId = resolving,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RssUiState())

    fun playPodcastEpisode(item: RssItemEntity) {
        val feedTitle = state.value.feeds.firstOrNull { it.id == item.feedId }?.title ?: "Podcast"
        playerController.playPodcastEpisode(item, feedTitle)
    }

    fun markEpisodePlayed(itemId: String, played: Boolean) {
        viewModelScope.launch {
            rssRepository.markEpisodePlayed(itemId, played)
        }
    }

    fun addFeed(url: String) {
        viewModelScope.launch {
            refreshing.value = true
            runCatching {
                rssRepository.addFeed(url)
            }.onSuccess { feed ->
                nextPageByFeed[feed.id] = 2
                canLoadMore.value = true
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
        nextPageByFeed.remove(feedId)
        viewModelScope.launch {
            rssRepository.deleteFeed(feedId)
        }
    }

    fun refreshAll() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            val errors = rssRepository.refreshAll()
            nextPageByFeed.clear()
            canLoadMore.value = true
            feedback.value = if (errors.isEmpty()) {
                "Feeds refreshed"
            } else {
                "Refresh errors: ${errors.joinToString("; ")}"
            }
            refreshing.value = false
        }
    }

    fun loadMore() {
        if (loadingMore.value || refreshing.value) return
        val feeds = state.value.feeds
        if (feeds.isEmpty()) return

        viewModelScope.launch {
            loadingMore.value = true
            var totalAdded = 0
            val errors = mutableListOf<String>()

            for (feed in feeds) {
                val page = nextPageByFeed.getOrDefault(feed.id, 2)
                rssRepository.loadMorePage(feed.id, page)
                    .onSuccess { added ->
                        if (added > 0) {
                            totalAdded += added
                            nextPageByFeed[feed.id] = page + 1
                        }
                    }
                    .onFailure { err ->
                        errors += "${feed.title}: ${err.message ?: "error"}"
                    }
            }

            if (totalAdded > 0) {
                canLoadMore.value = true
                feedback.value = "Loaded $totalAdded more items"
            } else if (errors.isNotEmpty()) {
                feedback.value = "Load more failed: ${errors.joinToString("; ")}"
            } else {
                canLoadMore.value = false
                feedback.value = "No more items available"
            }
            loadingMore.value = false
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
