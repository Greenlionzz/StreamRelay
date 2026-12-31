package com.streamrelay.torrent.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamrelay.torrent.core.discover.AudnexusClient
import com.streamrelay.torrent.core.discover.BookInfoResult
import com.streamrelay.torrent.core.discover.DiscoverBook
import com.streamrelay.torrent.core.discover.DiscoverRepository
import com.streamrelay.torrent.core.sources.SourceResult
import com.streamrelay.torrent.core.sources.SourceSearchBundle
import com.streamrelay.torrent.core.sources.SourceSearchManager
import com.streamrelay.torrent.core.sources.TrackerScrapeSummary
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingTransferDraft(
    val magnetUri: String,
    val title: String,
    val author: String = "",
    val coverUrl: String? = null,
    val summary: String? = null,
    val genre: String? = null
)

data class DiscoverUiState(
    val query: String = "",
    val selectedGenreLabel: String = DiscoverRepository.GENRE_FILTERS.first().first,
    val books: List<DiscoverBook> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val selectedBook: DiscoverBook? = null,
    val sourceBundle: SourceSearchBundle? = null,
    val isSearchingSources: Boolean = false,
    val resolvingResultUrl: String? = null,
    val sourceError: String? = null,
    val trackerScrapes: Map<String, TrackerScrapeSummary> = emptyMap(),
    val checkingSeederUrls: Set<String> = emptySet(),
    val activeSeederResult: SourceResult? = null,
    val activeSeederError: String? = null,
    val feedbackMessage: String? = null
)

class DiscoverViewModel(
    private val discoverRepository: DiscoverRepository,
    private val sourceSearchManager: SourceSearchManager,
    private val audiobookDao: AudiobookDao,
    private val appPreferences: AppPreferences,
    private val audnexusClient: AudnexusClient
) : ViewModel() {

    private val _state = MutableStateFlow(DiscoverUiState())
    val state: StateFlow<DiscoverUiState> = _state.asStateFlow()

    init {
        loadTopCharts(forceRefresh = false)
    }

    fun updateQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun submitSearch() {
        val q = _state.value.query.trim()
        if (q.isEmpty()) {
            selectGenre(DiscoverRepository.GENRE_FILTERS.first().first, "")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val country = appPreferences.prefs.first().discoverCountry
            runCatching {
                discoverRepository.searchAudiobooks(q, country = country)
            }.onSuccess { books ->
                _state.update { it.copy(books = books, isLoading = false) }
            }.onFailure { err ->
                _state.update { it.copy(isLoading = false, error = err.message ?: "Failed to search audiobooks") }
            }
        }
    }

    fun selectGenre(label: String, query: String) {
        _state.update { it.copy(selectedGenreLabel = label, query = query, error = null) }
        if (query.isBlank()) {
            loadTopCharts(forceRefresh = false)
        } else {
            submitSearch()
        }
    }

    fun refresh() {
        val q = _state.value.query.trim()
        if (q.isEmpty()) {
            loadTopCharts(forceRefresh = true)
        } else {
            viewModelScope.launch {
                _state.update { it.copy(isLoading = true, error = null) }
                val country = appPreferences.prefs.first().discoverCountry
                runCatching {
                    discoverRepository.searchAudiobooks(q, country = country, forceRefresh = true)
                }.onSuccess { books ->
                    _state.update { it.copy(books = books, isLoading = false) }
                }.onFailure { err ->
                    _state.update { it.copy(isLoading = false, error = err.message ?: "Refresh failed") }
                }
            }
        }
    }

    fun openBookDetail(book: DiscoverBook) {
        _state.update { it.copy(selectedBook = book, sourceError = null) }
    }

    fun dismissBookDetail() {
        _state.update { it.copy(selectedBook = null) }
    }

    suspend fun lookupBookInfo(title: String, author: String, asin: String? = null): BookInfoResult? {
        val region = runCatching { appPreferences.prefs.first().discoverCountry }.getOrDefault("us")
        return audnexusClient.fetchFullBookInfo(title = title, author = author, asin = asin, region = region)
    }

    fun saveToWantToRead(book: DiscoverBook) {
        viewModelScope.launch {
            val entity = AudiobookEntity(
                id = book.id,
                title = book.title,
                author = book.author,
                coverUrl = book.coverUrl,
                summary = book.summary,
                genre = book.genre,
                shelf = AudiobookEntity.SHELF_WANT_TO_READ,
                addedAt = System.currentTimeMillis()
            )
            val inserted = audiobookDao.insertIfAbsent(entity)
            _state.update {
                it.copy(
                    feedbackMessage = if (inserted != -1L) {
                        "Saved \"${book.title}\" to Want to Read"
                    } else {
                        "\"${book.title}\" is already in your Library"
                    }
                )
            }
        }
    }

    private val resolvedMagnets = mutableMapOf<String, String>()

    fun searchSources(title: String, author: String = "", book: DiscoverBook? = null) {
        resolvedMagnets.clear()
        if (book != null) {
            _state.update { it.copy(selectedBook = book) }
        }
        _state.update {
            it.copy(
                isSearchingSources = true,
                sourceBundle = SourceSearchBundle(title, emptyList(), emptyList()),
                sourceError = null,
                trackerScrapes = emptyMap(),
                checkingSeederUrls = emptySet(),
                activeSeederResult = null,
                activeSeederError = null
            )
        }
        viewModelScope.launch {
            runCatching {
                sourceSearchManager.search(query = title, author = author)
            }.onSuccess { bundle ->
                _state.update { it.copy(isSearchingSources = false, sourceBundle = bundle) }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isSearchingSources = false,
                        sourceError = err.message ?: "Source search failed"
                    )
                }
            }
        }
    }

    fun dismissSources() {
        resolvedMagnets.clear()
        _state.update {
            it.copy(
                sourceBundle = null,
                isSearchingSources = false,
                resolvingResultUrl = null,
                sourceError = null,
                trackerScrapes = emptyMap(),
                checkingSeederUrls = emptySet(),
                activeSeederResult = null,
                activeSeederError = null
            )
        }
    }

    fun openSeedersDialog(result: SourceResult, forceRefresh: Boolean = false) {
        _state.update {
            it.copy(
                activeSeederResult = result,
                activeSeederError = null
            )
        }
        val url = result.detailUrl
        val hasCached = _state.value.trackerScrapes.containsKey(url)
        val alreadyChecking = url in _state.value.checkingSeederUrls
        if (alreadyChecking || (hasCached && !forceRefresh)) return

        _state.update { it.copy(checkingSeederUrls = it.checkingSeederUrls + url) }
        viewModelScope.launch {
            runCatching {
                val magnet = resolvedMagnets[url] ?: sourceSearchManager.resolveMagnet(result).also {
                    resolvedMagnets[url] = it
                }
                sourceSearchManager.checkSeeders(
                    magnetUri = magnet,
                    sourceReportedSeeders = result.seeders
                )
            }.onSuccess { summary ->
                _state.update { cur ->
                    cur.copy(
                        trackerScrapes = cur.trackerScrapes + (url to summary),
                        checkingSeederUrls = cur.checkingSeederUrls - url,
                        activeSeederError = if (cur.activeSeederResult?.detailUrl == url) null else cur.activeSeederError
                    )
                }
            }.onFailure { err ->
                _state.update { cur ->
                    cur.copy(
                        checkingSeederUrls = cur.checkingSeederUrls - url,
                        activeSeederError = if (cur.activeSeederResult?.detailUrl == url) {
                            err.message ?: "Could not check active seeders"
                        } else {
                            cur.activeSeederError
                        }
                    )
                }
            }
        }
    }

    fun dismissSeedersDialog() {
        _state.update { it.copy(activeSeederResult = null, activeSeederError = null) }
    }

    fun selectSourceResult(
        result: SourceResult,
        onMagnetResolved: (PendingTransferDraft) -> Unit
    ) {
        val book = _state.value.selectedBook
        _state.update {
            it.copy(
                resolvingResultUrl = result.detailUrl,
                sourceError = null,
                activeSeederResult = null,
                activeSeederError = null
            )
        }
        viewModelScope.launch {
            runCatching {
                resolvedMagnets[result.detailUrl] ?: sourceSearchManager.resolveMagnet(result).also {
                    resolvedMagnets[result.detailUrl] = it
                }
            }.onSuccess { magnet ->
                resolvedMagnets.clear()
                _state.update {
                    it.copy(
                        resolvingResultUrl = null,
                        sourceBundle = null,
                        selectedBook = null,
                        trackerScrapes = emptyMap(),
                        checkingSeederUrls = emptySet()
                    )
                }
                onMagnetResolved(
                    PendingTransferDraft(
                        magnetUri = magnet,
                        title = book?.title ?: result.title,
                        author = book?.author.orEmpty(),
                        coverUrl = book?.coverUrl ?: result.coverUrl,
                        summary = book?.summary,
                        genre = book?.genre
                    )
                )
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        resolvingResultUrl = null,
                        sourceError = err.message ?: "Could not extract magnet link"
                    )
                }
            }
        }
    }

    fun consumeFeedback() {
        _state.update { it.copy(feedbackMessage = null) }
    }

    private fun loadTopCharts(forceRefresh: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val country = appPreferences.prefs.first().discoverCountry
            runCatching {
                discoverRepository.getTopAudiobooks(country = country, forceRefresh = forceRefresh)
            }.onSuccess { books ->
                _state.update { it.copy(books = books, isLoading = false) }
            }.onFailure { err ->
                _state.update { it.copy(isLoading = false, error = err.message ?: "Could not load top audiobooks") }
            }
        }
    }
}
