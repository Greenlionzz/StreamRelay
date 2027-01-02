package com.streamrelay.torrent.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamrelay.torrent.core.discover.AudnexusClient
import com.streamrelay.torrent.core.discover.BookCoverLookup
import com.streamrelay.torrent.core.discover.BookInfoResult
import com.streamrelay.torrent.core.discover.RichBookMetadata
import com.streamrelay.torrent.core.library.FacetGroup
import com.streamrelay.torrent.core.library.LibraryOrganizer
import com.streamrelay.torrent.core.library.SeriesGroup
import com.streamrelay.torrent.core.player.AudioChapter
import com.streamrelay.torrent.core.player.AudioTrack
import com.streamrelay.torrent.core.player.AudioTrackCodec
import com.streamrelay.torrent.core.player.ChannelLibrarySync
import com.streamrelay.torrent.core.player.ChapterCodec
import com.streamrelay.torrent.core.player.M4bChapterExtractor
import com.streamrelay.torrent.core.player.PlayerController
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.core.player.SharedChunkCache
import com.streamrelay.torrent.core.stats.StatsCalculator
import com.streamrelay.torrent.core.stats.StatsSummary
import com.streamrelay.torrent.core.sync.GistSyncManager
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.AudiobookDao
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkDao
import com.streamrelay.torrent.data.local.BookmarkEntity
import com.streamrelay.torrent.data.local.CollectionBookEntity
import com.streamrelay.torrent.data.local.CollectionDao
import com.streamrelay.torrent.data.local.CollectionEntity
import com.streamrelay.torrent.data.local.ListenEventDao
import com.streamrelay.torrent.data.local.ListenEventEntity
import com.streamrelay.torrent.data.local.ListeningSessionDao
import com.streamrelay.torrent.data.local.UserPrefs
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryShelfTab(val label: String) {
    NOW_PLAYING("Now Playing"),
    WANT_TO_READ("Want to Read"),
    CHANNEL("Channel"),
    SERIES("Series"),
    COLLECTIONS("Collections"),
    AUTHORS("Authors"),
    NARRATORS("Narrators"),
    GENRES("Genres"),
    FINISHED("Finished"),
    BOOKMARKS("Bookmarks")
}

data class LibraryUiState(
    val allBooks: List<AudiobookEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val collections: List<CollectionEntity> = emptyList(),
    val collectionBooks: List<CollectionBookEntity> = emptyList(),
    val listenHistory: List<ListenEventEntity> = emptyList(),
    val stats: StatsSummary = StatsSummary(),
    val yearlyBookGoal: Int = UserPrefs.DEFAULT_YEARLY_BOOK_GOAL,
    val dailyMinutesGoal: Int = UserPrefs.DEFAULT_DAILY_MINUTES_GOAL,
    val playerState: PlayerState = PlayerState(),
    val isSyncing: Boolean = false,
    val isFetchingChapters: Boolean = false,
    val isExtractingM4bChapters: Boolean = false,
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

    val seriesGroups: List<SeriesGroup>
        get() = LibraryOrganizer.groupBySeries(allBooks)

    val authorGroups: List<FacetGroup>
        get() = LibraryOrganizer.groupByAuthor(allBooks)

    val narratorGroups: List<FacetGroup>
        get() = LibraryOrganizer.groupByNarrator(allBooks)

    val genreGroups: List<FacetGroup>
        get() = LibraryOrganizer.groupByGenre(allBooks)

    val upNextQueue: List<AudiobookEntity>
        get() = allBooks.filter { it.queueOrder != null }.sortedBy { it.queueOrder }

    fun booksInCollection(collectionId: String): List<AudiobookEntity> {
        val byId = booksById
        return collectionBooks
            .filter { it.collectionId == collectionId }
            .sortedBy { it.position }
            .mapNotNull { byId[it.audiobookId] }
    }
}

class LibraryViewModel(
    private val audiobookDao: AudiobookDao,
    private val bookmarkDao: BookmarkDao,
    private val collectionDao: CollectionDao,
    private val listenEventDao: ListenEventDao,
    private val listeningSessionDao: ListeningSessionDao,
    private val channelLibrarySync: ChannelLibrarySync,
    private val playerController: PlayerController,
    private val appPreferences: AppPreferences,
    private val gistSyncManager: GistSyncManager,
    private val audnexusClient: AudnexusClient,
    private val bookCoverLookup: BookCoverLookup,
    private val telegramClient: TelegramClient,
    private val sharedChunkCache: SharedChunkCache
) : ViewModel() {

    private val syncing = MutableStateFlow(false)
    private val fetchingChapters = MutableStateFlow(false)
    private val extractingM4bChapters = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    private val coreFlow = combine(
        audiobookDao.observeAll(),
        bookmarkDao.observeAll(),
        collectionDao.observeCollections(),
        collectionDao.observeAllCollectionBooks(),
        playerController.state
    ) { books, marks, cols, colBooks, player ->
        CoreData(books, marks, cols, colBooks, player)
    }

    private val metaFlow = combine(
        listenEventDao.observeRecent(),
        listeningSessionDao.observeAll(),
        appPreferences.prefs,
        combine(syncing, fetchingChapters, extractingM4bChapters, message) { s, fc, em, m ->
            FlagsData(s, fc, em, m)
        }
    ) { events, sessions, prefs, flags ->
        MetaData(events, sessions, prefs, flags.isSyncing, flags.isFetchingChapters, flags.isExtractingM4b, flags.message)
    }

    val state: StateFlow<LibraryUiState> = combine(coreFlow, metaFlow) { core, meta ->
        LibraryUiState(
            allBooks = core.books,
            bookmarks = core.marks,
            collections = core.collections,
            collectionBooks = core.collectionBooks,
            listenHistory = meta.events,
            stats = StatsCalculator.calculate(meta.sessions, core.books),
            yearlyBookGoal = meta.prefs.yearlyBookGoal,
            dailyMinutesGoal = meta.prefs.dailyMinutesGoal,
            playerState = core.player,
            isSyncing = meta.isSyncing,
            isFetchingChapters = meta.isFetchingChapters,
            isExtractingM4bChapters = meta.isExtractingM4b,
            statusMessage = meta.message
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    private data class CoreData(
        val books: List<AudiobookEntity>,
        val marks: List<BookmarkEntity>,
        val collections: List<CollectionEntity>,
        val collectionBooks: List<CollectionBookEntity>,
        val player: PlayerState
    )

    private data class FlagsData(
        val isSyncing: Boolean,
        val isFetchingChapters: Boolean,
        val isExtractingM4b: Boolean,
        val message: String?
    )

    private data class MetaData(
        val events: List<ListenEventEntity>,
        val sessions: List<com.streamrelay.torrent.data.local.ListeningSessionEntity>,
        val prefs: UserPrefs,
        val isSyncing: Boolean,
        val isFetchingChapters: Boolean,
        val isExtractingM4b: Boolean,
        val message: String?
    )

    fun syncChannel() {
        if (syncing.value) return
        viewModelScope.launch {
            val prefs = appPreferences.prefs.first()
            val chatId = prefs.defaultChatId
            if (chatId == null) {
                message.value = "Select a default Telegram channel in Settings first."
                return@launch
            }
            syncing.value = true
            runCatching {
                val res = channelLibrarySync.syncChannel(chatId, fetchMissingCovers = false)
                var gistError: String? = null
                val gistPulled = if (prefs.hasGistSync) {
                    runCatching { gistSyncManager.syncNow().pulledCount }
                        .onFailure { gistError = it.message ?: "Gist sync failed" }
                        .getOrDefault(0)
                } else {
                    0
                }
                val enriched = runCatching { channelLibrarySync.enrichMissingCovers() }.getOrDefault(0)
                Triple(res, gistPulled to gistError, enriched)
            }.onSuccess { (res, gistOutcome, enriched) ->
                val (gistPulled, gistError) = gistOutcome
                message.value = buildString {
                    append("Synced: ${res.discoveredBooks} new, ${res.updatedBooks} updated")
                    if (gistPulled > 0) append(" · $gistPulled progress")
                    if (enriched > 0) append(" · $enriched covers")
                    if (!gistError.isNullOrBlank()) append(" · Gist error: $gistError")
                }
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
    fun extendSleepTimer(extraMinutes: Int = 5) = playerController.extendSleepTimer(extraMinutes)
    fun toggleSkipSilence() = playerController.toggleSkipSilence()
    fun toggleVolumeBoost() = playerController.toggleVolumeBoost()

    fun jumpToChapter(chapter: AudioChapter) {
        val book = state.value.booksById[state.value.playerState.currentBookId] ?: return
        playerController.playBook(book, trackIndex = chapter.trackIndex, positionMs = chapter.startMs)
    }

    fun jumpToHistoryEvent(event: ListenEventEntity) {
        val book = state.value.booksById[event.audiobookId] ?: return
        playerController.playBook(book, trackIndex = event.trackIndex, positionMs = event.positionMs)
        message.value = "Jumped to ${formatTimestamp(event.positionMs)}"
    }

    fun clearListenHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            listenEventDao.clearAll()
            message.value = "Listen history cleared"
        }
    }

    fun moveShelf(bookId: String, shelf: String) {
        viewModelScope.launch {
            val finishedAt = if (shelf == AudiobookEntity.SHELF_FINISHED) System.currentTimeMillis() else null
            audiobookDao.updateShelf(bookId, shelf, finishedAt)
            gistSyncManager.scheduleAutoSync()
        }
    }

    fun deleteBook(bookId: String) {
        viewModelScope.launch { audiobookDao.deleteById(bookId) }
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
            gistSyncManager.scheduleAutoSync()
            message.value = "Bookmark saved at ${formatTimestamp(ps.positionMs)}"
        }
    }

    fun jumpToBookmark(bookmark: BookmarkEntity) {
        val book = state.value.booksById[bookmark.audiobookId] ?: return
        playerController.playBook(book, trackIndex = bookmark.trackIndex, positionMs = bookmark.positionMs)
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch { bookmarkDao.deleteById(id) }
    }

    // --- Chapters & Metadata Editor ---

    fun fetchChaptersForBook(book: AudiobookEntity, asinOverride: String? = null) {
        if (fetchingChapters.value) return
        viewModelScope.launch {
            fetchingChapters.value = true
            runCatching {
                val region = appPreferences.prefs.first().discoverCountry
                var asin = asinOverride?.trim()?.uppercase()?.takeIf { it.length >= 8 }
                    ?: book.asin?.trim()?.uppercase()?.takeIf { it.length >= 8 }
                if (asin == null) {
                    val found = audnexusClient.searchBooks(book.title, book.author, region, limit = 3).firstOrNull()
                    asin = found?.asin
                    if (asin != null && book.asin.isNullOrBlank()) {
                        audiobookDao.updateBookMetadata(
                            id = book.id,
                            title = book.title,
                            author = book.author.ifBlank { found?.author.orEmpty() },
                            narrator = book.narrator.ifBlank { found?.narrator.orEmpty() },
                            seriesName = book.seriesName ?: found?.seriesName,
                            seriesIndex = book.seriesIndex ?: found?.seriesIndex,
                            releaseYear = book.releaseYear ?: found?.releaseYear,
                            genre = book.genre ?: found?.genre,
                            summary = book.summary ?: found?.summary,
                            coverUrl = book.coverUrl ?: found?.coverUrl,
                            asin = asin
                        )
                    }
                }
                if (asin == null) error("Could not find an Audible ASIN for \"${book.title}\".")
                val chapters = audnexusClient.lookupChaptersByAsin(asin, region)
                if (chapters.isEmpty()) error("No Audnexus chapters found for ASIN $asin.")
                audiobookDao.updateChapters(book.id, ChapterCodec.encode(chapters))
                playerController.invalidateBookChaptersIfConnected(book.id)
                gistSyncManager.scheduleAutoSync()
                chapters.size
            }.onSuccess { count ->
                message.value = "Loaded $count chapters from Audnexus"
            }.onFailure { err ->
                message.value = err.message ?: "Chapter lookup failed"
            }
            fetchingChapters.value = false
        }
    }

    /**
     * Optional on-demand reader for embedded `.m4b` / `.m4a` / `.mp4` chapter markers stored in
     * Telegram. Reads only MP4 metadata boxes (and tiny text title samples for QuickTime tracks)
     * without downloading the full audiobook. Leaves existing chapters untouched if none are found.
     */
    fun extractM4bChaptersForBook(book: AudiobookEntity) {
        if (extractingM4bChapters.value || fetchingChapters.value) return
        val tracks = AudioTrackCodec.decode(book.tracksJson)
        if (!M4bChapterExtractor.isM4bBook(tracks)) {
            message.value = "No M4B/MP4 audio track found for \"${book.title}\"."
            return
        }
        viewModelScope.launch {
            extractingM4bChapters.value = true
            runCatching {
                val chapters = withContext(Dispatchers.IO) {
                    M4bChapterExtractor.extractFromTelegramTracks(
                        telegramClient = telegramClient,
                        tracks = tracks,
                        sharedCache = sharedChunkCache
                    )
                }
                if (chapters.isEmpty()) {
                    return@runCatching 0
                }
                withContext(Dispatchers.IO) {
                    audiobookDao.updateChapters(book.id, ChapterCodec.encode(chapters))
                }
                playerController.invalidateBookChaptersIfConnected(book.id)
                gistSyncManager.scheduleAutoSync()
                chapters.size
            }.onSuccess { count ->
                message.value = if (count > 0) {
                    "Loaded $count chapters from M4B file"
                } else {
                    "No embedded chapters found in this M4B file"
                }
            }.onFailure { err ->
                message.value = err.message?.let { "M4B chapter read failed: $it" }
                    ?: "Could not read M4B chapters"
            }
            extractingM4bChapters.value = false
        }
    }

    fun saveChapters(bookId: String, chapters: List<AudioChapter>) {
        viewModelScope.launch(Dispatchers.IO) {
            val cleaned = chapters.sortedWith(compareBy({ it.trackIndex }, { it.startMs }))
            audiobookDao.updateChapters(bookId, ChapterCodec.encode(cleaned))
            playerController.invalidateBookChaptersIfConnected(bookId)
            gistSyncManager.scheduleAutoSync()
            message.value = "Chapters saved (${cleaned.size})"
        }
    }

    suspend fun lookupBookInfo(title: String, author: String, asin: String? = null): BookInfoResult? {
        val region = runCatching { appPreferences.prefs.first().discoverCountry }.getOrDefault("us")
        return audnexusClient.fetchFullBookInfo(title = title, author = author, asin = asin, region = region)
    }

    suspend fun lookupRichMetadata(title: String, author: String): List<RichBookMetadata> =
        withContext(Dispatchers.IO) {
            val region = runCatching { appPreferences.prefs.first().discoverCountry }.getOrDefault("us")
            val audibleHits = runCatching { audnexusClient.searchBooks(title, author, region, limit = 5) }
                .getOrDefault(emptyList())
            val otherHits = runCatching {
                val res = bookCoverLookup.lookup(rawQuery = title, authorHint = author, country = region, limit = 6)
                res.matches.map {
                    RichBookMetadata(
                        provider = res.sourceLabel ?: "iTunes",
                        title = it.title,
                        author = it.author,
                        genre = it.genre,
                        summary = it.summary,
                        coverUrl = it.coverUrl,
                        releaseYear = it.releaseDate?.take(4)?.toIntOrNull()
                    )
                }
            }.getOrDefault(emptyList())
            (audibleHits + otherHits)
        }

    fun saveBookMetadata(
        bookId: String,
        title: String,
        author: String,
        narrator: String,
        seriesName: String?,
        seriesIndex: Float?,
        releaseYear: Int?,
        genre: String?,
        summary: String?,
        coverUrl: String?,
        asin: String?
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            audiobookDao.updateBookMetadata(
                id = bookId,
                title = title.trim().ifBlank { "Untitled" },
                author = author.trim(),
                narrator = narrator.trim(),
                seriesName = seriesName?.trim()?.takeIf { it.isNotBlank() },
                seriesIndex = seriesIndex,
                releaseYear = releaseYear,
                genre = genre?.trim()?.takeIf { it.isNotBlank() },
                summary = summary?.trim()?.takeIf { it.isNotBlank() },
                coverUrl = coverUrl?.trim()?.takeIf { it.isNotBlank() },
                asin = asin?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            )
            gistSyncManager.scheduleAutoSync()
            message.value = "Book details saved"
        }
    }

    // --- Collections ---

    fun createCollection(name: String, description: String = "") {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            collectionDao.upsertCollection(
                CollectionEntity(UUID.randomUUID().toString(), clean, description.trim(), now, now)
            )
            message.value = "Created collection \"$clean\""
        }
    }

    fun deleteCollection(id: String) {
        viewModelScope.launch(Dispatchers.IO) { collectionDao.deleteCollection(id) }
    }

    fun addBookToCollection(collectionId: String, bookId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val pos = collectionDao.nextPosition(collectionId)
            collectionDao.upsertCollectionBook(
                CollectionBookEntity(collectionId, bookId, pos, System.currentTimeMillis())
            )
            message.value = "Added to collection"
        }
    }

    fun removeBookFromCollection(collectionId: String, bookId: String) {
        viewModelScope.launch(Dispatchers.IO) { collectionDao.removeBook(collectionId, bookId) }
    }

    fun playCollection(collectionId: String) {
        val books = state.value.booksInCollection(collectionId).filter { it.hasPlayableAudio }
        if (books.isEmpty()) {
            message.value = "No playable books in this collection yet."
            return
        }
        viewModelScope.launch {
            audiobookDao.clearQueue()
            books.drop(1).forEachIndexed { idx, b ->
                audiobookDao.updateQueueOrder(b.id, idx)
            }
            playerController.playBook(books.first())
        }
    }

    // --- Up Next Queue ---

    fun addToQueue(bookId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = audiobookDao.getQueuedBooks()
            if (current.any { it.id == bookId }) return@launch
            val nextOrder = (current.maxOfOrNull { it.queueOrder ?: 0 } ?: -1) + 1
            audiobookDao.updateQueueOrder(bookId, nextOrder)
            message.value = "Added to Up Next"
        }
    }

    fun playNextInQueue(bookId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val others = audiobookDao.getQueuedBooks().filter { it.id != bookId }
            audiobookDao.updateQueueOrder(bookId, 0)
            others.forEachIndexed { idx, b -> audiobookDao.updateQueueOrder(b.id, idx + 1) }
            message.value = "Queued to play next"
        }
    }

    fun removeFromQueue(bookId: String) {
        viewModelScope.launch(Dispatchers.IO) { audiobookDao.updateQueueOrder(bookId, null) }
    }

    fun moveQueueItem(bookId: String, direction: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val list = audiobookDao.getQueuedBooks().toMutableList()
            val idx = list.indexOfFirst { it.id == bookId }
            if (idx == -1) return@launch
            val target = (idx + direction).coerceIn(0, list.lastIndex)
            if (target == idx) return@launch
            val item = list.removeAt(idx)
            list.add(target, item)
            list.forEachIndexed { i, b -> audiobookDao.updateQueueOrder(b.id, i) }
        }
    }

    fun clearQueue() {
        viewModelScope.launch(Dispatchers.IO) { audiobookDao.clearQueue() }
    }

    fun saveGoals(yearlyBookGoal: Int, dailyMinutesGoal: Int) {
        viewModelScope.launch {
            val prefs = appPreferences.prefs.first()
            appPreferences.saveGoalsAndQueueSettings(
                autoPlayNextInSeries = prefs.autoPlayNextInSeries,
                yearlyBookGoal = yearlyBookGoal,
                dailyMinutesGoal = dailyMinutesGoal
            )
            message.value = "Goals updated"
        }
    }

    fun tracksFor(book: AudiobookEntity): List<AudioTrack> = AudioTrackCodec.decode(book.tracksJson)
    fun chaptersFor(book: AudiobookEntity): List<AudioChapter> = ChapterCodec.decode(book.chaptersJson)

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
