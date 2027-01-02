package com.streamrelay.torrent.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.ui.discover.DiscoverScreen
import com.streamrelay.torrent.ui.discover.DiscoverViewModel
import com.streamrelay.torrent.ui.discover.PendingTransferDraft
import com.streamrelay.torrent.ui.discover.SourceResultsSheet
import com.streamrelay.torrent.ui.library.AddBookmarkSheet
import com.streamrelay.torrent.ui.library.FullScreenNowPlaying
import com.streamrelay.torrent.ui.library.LibraryScreen
import com.streamrelay.torrent.ui.library.LibraryShelfTab
import com.streamrelay.torrent.ui.library.LibraryViewModel
import com.streamrelay.torrent.ui.library.PlayerBackdrop
import com.streamrelay.torrent.ui.library.formatTimestamp
import com.streamrelay.torrent.ui.rss.RssScreen
import com.streamrelay.torrent.ui.rss.RssViewModel
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.GlassBorder
import com.streamrelay.torrent.ui.theme.LocalFloatingBottomInset
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayEmptyState
import com.streamrelay.torrent.ui.theme.RelayMotion
import com.streamrelay.torrent.ui.theme.RelayProgressBar
import com.streamrelay.torrent.ui.theme.glassBackground
import com.streamrelay.torrent.ui.theme.pressFeedback
import com.streamrelay.torrent.ui.theme.rememberReducedMotion
import com.streamrelay.torrent.ui.theme.tabular
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

enum class AppTab(val label: String, val icon: ImageVector) {
    DISCOVER("Discover", Icons.Filled.Explore),
    LIBRARY("Library", Icons.AutoMirrored.Filled.LibraryBooks),
    RSS("RSS", Icons.Filled.RssFeed),
    TRANSFERS("Transfers", Icons.Filled.SwapVert)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamRelayAppNav(
    mainViewModel: MainViewModel,
    discoverViewModel: DiscoverViewModel,
    libraryViewModel: LibraryViewModel,
    rssViewModel: RssViewModel
) {
    val mainState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val hasUnseenCrash by CrashLogger.hasUnseenCrash.collectAsStateWithLifecycle()
    val showCrashUi = CrashLogger.isEnabled && hasUnseenCrash
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()

    var showCrashLog by remember { mutableStateOf(false) }

    LaunchedEffect(mainState.errorBanner) {
        mainState.errorBanner?.let {
            snackbarHostState.showSnackbar(it)
            mainViewModel.clearError()
        }
    }

    if (CrashLogger.isEnabled && showCrashLog) {
        CrashLogDialog(
            onDismiss = {
                CrashLogger.dismissCrashBanner()
                showCrashLog = false
            }
        )
    }

    if (mainState.authState !is TelegramAuthState.Ready) {
        TelegramLoginScreen(
            state = mainState,
            hasUnseenCrash = showCrashUi,
            onOpenCrashLog = { if (CrashLogger.isEnabled) showCrashLog = true },
            snackbarHostState = snackbarHostState,
            viewModel = mainViewModel
        )
        return
    }

    val discoverState by discoverViewModel.state.collectAsStateWithLifecycle()
    val libraryState by libraryViewModel.state.collectAsStateWithLifecycle()
    val rssState by rssViewModel.state.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(AppTab.DISCOVER) }
    var libraryTab by remember { mutableStateOf(LibraryShelfTab.NOW_PLAYING) }
    var isPlayerExpanded by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDraft by remember { mutableStateOf<PendingTransferDraft?>(null) }
    var dismissedContinueIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(libraryState.playerState.hasActiveItem) {
        if (!libraryState.playerState.hasActiveItem) isPlayerExpanded = false
    }

    LaunchedEffect(mainState.pendingSourceUri) {
        if (mainState.pendingSourceUri != null) {
            isPlayerExpanded = false
            currentTab = AppTab.TRANSFERS
            pendingDraft = null
            showAddDialog = true
        }
    }

    if (showSettings) {
        SettingsDialog(
            prefs = mainState.prefs,
            channels = mainState.channels,
            syncingGist = mainState.syncingGist,
            seedrDeviceCode = mainState.seedrDeviceCode,
            seedrConnecting = mainState.seedrConnecting,
            seedrPollStatus = mainState.seedrPollStatus,
            onSaveSources = mainViewModel::saveSources,
            onSavePlaybackSettings = mainViewModel::savePlaybackSettings,
            onSaveAutoSleepSettings = mainViewModel::saveAutoSleepSettings,
            onSaveGoalsAndQueueSettings = mainViewModel::saveGoalsAndQueueSettings,
            onExportBackup = mainViewModel::exportBackupToUri,
            onImportBackup = mainViewModel::importBackupFromUri,
            onSaveGistSettings = mainViewModel::saveGistSettings,
            onSyncGistNow = mainViewModel::syncGistNow,
            onLoginSeedrPassword = mainViewModel::loginSeedrWithPassword,
            onStartSeedrAuth = mainViewModel::startSeedrDeviceAuth,
            onCheckSeedrAuthNow = mainViewModel::checkSeedrAuthNow,
            onCancelSeedrAuth = mainViewModel::cancelSeedrDeviceAuth,
            onDisconnectSeedr = mainViewModel::disconnectSeedr,
            onSaveSeedrAutoDelete = mainViewModel::saveSeedrAutoDelete,
            onRefreshSeedrQuota = mainViewModel::refreshSeedrQuota,
            onSaveUploadConcurrency = mainViewModel::saveUploadConcurrency,
            onSelectDefaultChat = mainViewModel::selectDefaultChat,
            onRefreshChannels = mainViewModel::refreshChannels,
            onCreateChannel = mainViewModel::createPrivateChannel,
            onLogout = mainViewModel::logout,
            onDismiss = { showSettings = false }
        )
    }

    if (showAddDialog) {
        val draft = pendingDraft
        AddTorrentDialog(
            initialSourceUri = draft?.magnetUri ?: mainState.pendingSourceUri.orEmpty(),
            initialIsTorrentFile = if (draft != null) false else mainState.pendingIsTorrentFile,
            initialDraft = draft,
            channels = mainState.channels,
            defaultChatId = mainState.prefs.defaultChatId,
            defaultThreshold = mainState.prefs.defaultThresholdPercent,
            defaultChunkMb = mainState.prefs.defaultChunkSizeMb,
            defaultDeleteChunks = mainState.prefs.deleteChunksAfterUpload,
            seedrConnected = mainState.prefs.hasSeedr,
            onRefreshChannels = mainViewModel::refreshChannels,
            onCreateChannel = mainViewModel::createPrivateChannel,
            onPickTorrentUri = mainViewModel::copyTorrentToCache,
            onExtractTorrentName = mainViewModel::extractTorrentName,
            onLookupBookCovers = mainViewModel::lookupBookCovers,
            onInspectTorrentFiles = mainViewModel::inspectTorrentFiles,
            onInspectLocalFiles = mainViewModel::inspectLocalAudioFiles,
            onConfirmLocalFiles = { files, chatId, chunkMb, deleteChunks, resolvedDraft, releaseYear ->
                showAddDialog = false
                pendingDraft = null
                mainViewModel.consumePendingSource()
                mainViewModel.addLocalAudioFiles(
                    files = files,
                    targetChatId = chatId,
                    chunkSizeMb = chunkMb,
                    deleteStagedAfterUpload = deleteChunks,
                    linkedBook = resolvedDraft,
                    releaseYear = releaseYear
                )
                isPlayerExpanded = false
                currentTab = AppTab.TRANSFERS
            },
            onDismiss = {
                showAddDialog = false
                pendingDraft = null
                mainViewModel.consumePendingSource()
            },
            onConfirm = { uri, isFile, chatId, threshold, chunkMb, deleteChunks, resolvedDraft, engineType, selectedIndices, selectedPaths ->
                showAddDialog = false
                pendingDraft = null
                mainViewModel.consumePendingSource()
                mainViewModel.addTorrent(
                    sourceUri = uri,
                    isTorrentFile = isFile,
                    targetChatId = chatId,
                    thresholdPercent = threshold,
                    chunkSizeMb = chunkMb,
                    deleteChunksAfterUpload = deleteChunks,
                    linkedBook = resolvedDraft,
                    engineType = engineType,
                    selectedFileIndices = selectedIndices,
                    selectedFilePaths = selectedPaths
                )
                isPlayerExpanded = false
                currentTab = AppTab.TRANSFERS
            }
        )
    }

    if (currentTab != AppTab.DISCOVER && discoverState.sourceBundle != null) {
        SourceResultsSheet(
            bundle = discoverState.sourceBundle!!,
            isSearching = discoverState.isSearchingSources,
            resolvingUrl = discoverState.resolvingResultUrl,
            error = discoverState.sourceError,
            trackerScrapes = discoverState.trackerScrapes,
            checkingSeederUrls = discoverState.checkingSeederUrls,
            activeSeederResult = discoverState.activeSeederResult,
            activeSeederError = discoverState.activeSeederError,
            onCheckSeeders = discoverViewModel::openSeedersDialog,
            onDismissSeedersDialog = discoverViewModel::dismissSeedersDialog,
            onSelect = { result ->
                discoverViewModel.selectSourceResult(result) { draft ->
                    pendingDraft = draft
                    showAddDialog = true
                }
            },
            onDismiss = discoverViewModel::dismissSources
        )
    }

    val isFullPlayerOpen = isPlayerExpanded && libraryState.playerState.hasActiveItem
    val showMiniPlayer = libraryState.playerState.hasActiveItem && !isFullPlayerOpen
    val continueListeningBooks = remember(libraryState.allBooks, dismissedContinueIds) {
        libraryState.allBooks.filter {
            it.hasPlayableAudio &&
                (it.shelf == AudiobookEntity.SHELF_NOW_PLAYING || it.positionMs > 0L) &&
                it.id !in dismissedContinueIds
        }
    }

    val openPlayer: () -> Unit = {
        if (libraryState.playerState.hasActiveItem) {
            isPlayerExpanded = true
        }
    }

    val tabContent: @Composable (Boolean, Modifier) -> Unit = { useRail, mod ->
        Column(modifier = mod) {
            if (showCrashUi && !isFullPlayerOpen) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    CrashBannerCard(onClick = { showCrashLog = true })
                }
            }
            AnimatedContent(
                targetState = currentTab,
                transitionSpec = {
                    val enter = if (reducedMotion) {
                        fadeIn(tween(RelayMotion.TabSwapMs, easing = RelayMotion.EaseOut))
                    } else {
                        fadeIn(tween(RelayMotion.TabSwapMs, easing = RelayMotion.EaseOut)) +
                            slideInVertically(tween(RelayMotion.TabSwapMs, easing = RelayMotion.EaseOut)) { it / 48 }
                    }
                    val exit = fadeOut(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut))
                    enter togetherWith exit
                },
                label = "tab_content",
                modifier = Modifier.weight(1f)
            ) { tab ->
                when (tab) {
                    AppTab.DISCOVER -> {
                        DiscoverScreen(
                            state = discoverState,
                            continueListeningBooks = continueListeningBooks,
                            showInlineSearch = !useRail,
                            onQueryChange = discoverViewModel::updateQuery,
                            onSearch = discoverViewModel::submitSearch,
                            onSelectGenre = discoverViewModel::selectGenre,
                            onRefresh = discoverViewModel::refresh,
                            onBookClick = discoverViewModel::openBookDetail,
                            onDismissBook = discoverViewModel::dismissBookDetail,
                            onSaveWantToRead = discoverViewModel::saveToWantToRead,
                            onFindMagnet = discoverViewModel::searchSources,
                            onDismissSources = discoverViewModel::dismissSources,
                            onSelectSourceResult = { result ->
                                discoverViewModel.selectSourceResult(result) { draft ->
                                    pendingDraft = draft
                                    showAddDialog = true
                                }
                            },
                            onCheckSeeders = discoverViewModel::openSeedersDialog,
                            onDismissSeedersDialog = discoverViewModel::dismissSeedersDialog,
                            onLookupBookInfo = discoverViewModel::lookupBookInfo,
                            onPlayBook = { book ->
                                libraryViewModel.playBook(book, null, null)
                                openPlayer()
                            },
                            onDismissContinue = { book ->
                                dismissedContinueIds = dismissedContinueIds + book.id
                            },
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            onConsumeFeedback = discoverViewModel::consumeFeedback
                        )
                    }

                    AppTab.LIBRARY -> {
                        LibraryScreen(
                            state = libraryState,
                            selectedTab = libraryTab,
                            isFullPlayerOpen = isFullPlayerOpen,
                            searchQuery = if (useRail) discoverState.query else "",
                            onSelectTab = { libraryTab = it },
                            onPlayBook = { book, track, pos ->
                                libraryViewModel.playBook(book, track, pos)
                                isPlayerExpanded = true
                            },
                            onTogglePlayPause = libraryViewModel::togglePlayPause,
                            onSeekTo = libraryViewModel::seekTo,
                            onSkipBy = libraryViewModel::skipBy,
                            onNextTrack = libraryViewModel::nextTrack,
                            onPreviousTrack = libraryViewModel::previousTrack,
                            onSetSpeed = libraryViewModel::setSpeed,
                            onSetSleepTimer = libraryViewModel::setSleepTimer,
                            onExtendSleepTimer = libraryViewModel::extendSleepTimer,
                            onToggleSkipSilence = libraryViewModel::toggleSkipSilence,
                            onToggleVolumeBoost = libraryViewModel::toggleVolumeBoost,
                            onCollapsePlayer = { isPlayerExpanded = false },
                            onMoveShelf = libraryViewModel::moveShelf,
                            onDeleteBook = libraryViewModel::deleteBook,
                            onDeleteBookFromChannel = libraryViewModel::deleteBookFromChannel,
                            onAddBookmark = libraryViewModel::addBookmark,
                            onJumpToBookmark = { mark ->
                                libraryViewModel.jumpToBookmark(mark)
                                isPlayerExpanded = true
                            },
                            onDeleteBookmark = libraryViewModel::deleteBookmark,
                            onFindMagnet = { book ->
                                discoverViewModel.searchSources(title = book.title, author = book.author)
                            },
                            onSyncChannel = libraryViewModel::syncChannel,
                            onJumpToChapter = libraryViewModel::jumpToChapter,
                            onJumpToHistoryEvent = { event ->
                                libraryViewModel.jumpToHistoryEvent(event)
                                isPlayerExpanded = true
                            },
                            onClearHistory = libraryViewModel::clearListenHistory,
                            onFetchChapters = libraryViewModel::fetchChaptersForBook,
                            onExtractM4bChapters = libraryViewModel::extractM4bChaptersForBook,
                            onSaveChapters = libraryViewModel::saveChapters,
                            onLookupBookInfo = libraryViewModel::lookupBookInfo,
                            onLookupRichMetadata = libraryViewModel::lookupRichMetadata,
                            onSaveBookMetadata = libraryViewModel::saveBookMetadata,
                            onCreateCollection = { name -> libraryViewModel.createCollection(name) },
                            onDeleteCollection = libraryViewModel::deleteCollection,
                            onAddBookToCollection = libraryViewModel::addBookToCollection,
                            onPlayCollection = { collectionId ->
                                libraryViewModel.playCollection(collectionId)
                                isPlayerExpanded = true
                            },
                            onAddToQueue = libraryViewModel::addToQueue,
                            onPlayNextInQueue = libraryViewModel::playNextInQueue,
                            onRemoveFromQueue = libraryViewModel::removeFromQueue,
                            onMoveQueueItem = libraryViewModel::moveQueueItem,
                            onClearQueue = libraryViewModel::clearQueue,
                            onSaveGoals = libraryViewModel::saveGoals,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            onConsumeMessage = libraryViewModel::consumeMessage
                        )
                    }

                    AppTab.RSS -> {
                        RssScreen(
                            state = rssState,
                            onAddFeed = rssViewModel::addFeed,
                            onDeleteFeed = rssViewModel::deleteFeed,
                            onRefreshAll = rssViewModel::refreshAll,
                            onLoadMore = rssViewModel::loadMore,
                            onTransferItem = { item ->
                                rssViewModel.transferItem(
                                    item = item,
                                    onMagnetReady = { magnet ->
                                        pendingDraft = PendingTransferDraft(
                                            magnetUri = magnet,
                                            title = item.title,
                                            author = item.author.orEmpty(),
                                            coverUrl = item.coverUrl,
                                            summary = item.summary
                                        )
                                        showAddDialog = true
                                    },
                                    onFallbackSearch = {
                                        discoverViewModel.searchSources(
                                            title = item.title,
                                            author = item.author.orEmpty()
                                        )
                                    }
                                )
                            },
                            onSearchSources = { item ->
                                discoverViewModel.searchSources(
                                    title = item.title,
                                    author = item.author.orEmpty()
                                )
                            },
                            onSaveWantToRead = rssViewModel::saveToWantToRead,
                            onPlayPodcastEpisode = { item ->
                                rssViewModel.playPodcastEpisode(item)
                                isPlayerExpanded = true
                            },
                            onMarkEpisodePlayed = rssViewModel::markEpisodePlayed,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            onConsumeMessage = rssViewModel::consumeMessage
                        )
                    }

                    AppTab.TRANSFERS -> {
                        val bottomInset = LocalFloatingBottomInset.current
                        Column(modifier = Modifier.fillMaxSize()) {
                            Text(
                                text = "Transfers",
                                style = MaterialTheme.typography.headlineSmall,
                                color = RelayColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                            if (mainState.tasks.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(start = 24.dp, end = 24.dp, bottom = bottomInset),
                                    contentAlignment = Alignment.Center
                                ) {
                                    RelayEmptyState(
                                        icon = Icons.Filled.SwapVert,
                                        title = "No active uploads or streams",
                                        subtitle = "Find a book in Discover or tap Add Book to upload a torrent or local file."
                                    )
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 360.dp),
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = 20.dp,
                                        end = 20.dp,
                                        top = 8.dp,
                                        bottom = bottomInset + 72.dp
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(mainState.tasks, key = { it.id }) { task ->
                                        TorrentTaskCard(
                                            task = task,
                                            live = mainState.liveProgress[task.id],
                                            coverUrl = mainState.taskCovers[task.id],
                                            seedrConnected = mainState.prefs.hasSeedr,
                                            onPause = { mainViewModel.pauseTorrent(task.id) },
                                            onResume = { mainViewModel.resumeTorrent(task.id) },
                                            onCancel = { mainViewModel.cancelTorrent(task.id) },
                                            onDelete = { mainViewModel.deleteTask(task.id) },
                                            onSwitchToSeedr = { mainViewModel.switchTaskToSeedr(task.id) },
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut),
                                                placementSpec = RelayMotion.settleSpring()
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .glassBackground()
    ) {
        val screenWidth = maxWidth
        val useRail = screenWidth >= 840.dp
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        val floatingChromeHeight = when {
            useRail && showMiniPlayer -> 68.dp + 16.dp
            useRail -> 0.dp
            showMiniPlayer -> 68.dp + 8.dp + 72.dp + 12.dp
            else -> 72.dp + 12.dp
        }
        val floatingBottomInset = navBarBottom + floatingChromeHeight + 24.dp

        val fabTargetOffset = when {
            useRail && showMiniPlayer -> 88.dp
            useRail -> 20.dp
            showMiniPlayer -> 168.dp
            else -> 92.dp
        }
        val fabBottomOffset by animateDpAsState(
            targetValue = fabTargetOffset,
            animationSpec = RelayMotion.settleSpring(),
            label = "fab_offset"
        )

        val snackbarBottomOffset by animateDpAsState(
            targetValue = when {
                useRail && showMiniPlayer -> 92.dp
                useRail -> 20.dp
                showMiniPlayer -> 168.dp
                else -> 92.dp
            },
            animationSpec = RelayMotion.settleSpring(),
            label = "snackbar_offset"
        )

        val shellScale by animateFloatAsState(
            targetValue = if (isFullPlayerOpen && !reducedMotion) 0.965f else 1f,
            animationSpec = tween(durationMillis = 320, easing = RelayMotion.DrawerCurve),
            label = "shell_scale"
        )
        val shellAlpha by animateFloatAsState(
            targetValue = if (isFullPlayerOpen) 0.65f else 1f,
            animationSpec = tween(durationMillis = 260, easing = RelayMotion.EaseOut),
            label = "shell_alpha"
        )

        var showPlayerBookmarkSheet by remember { mutableStateOf(false) }
        if (showPlayerBookmarkSheet) {
            AddBookmarkSheet(
                timestampMs = libraryState.playerState.positionMs,
                onDismiss = { showPlayerBookmarkSheet = false },
                onSave = { label, note ->
                    showPlayerBookmarkSheet = false
                    libraryViewModel.addBookmark(label, note)
                }
            )
        }

        CompositionLocalProvider(LocalFloatingBottomInset provides floatingBottomInset) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.statusBars,
                modifier = Modifier.graphicsLayer {
                    scaleX = shellScale
                    scaleY = shellScale
                    alpha = shellAlpha
                }
            ) { statusPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(statusPadding)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Global Vyse-style top header bar
                        VyseTopBar(
                            isWide = useRail,
                            searchQuery = discoverState.query,
                            isSyncing = libraryState.isSyncing,
                            showCrashUi = showCrashUi,
                            showAddButton = currentTab != AppTab.TRANSFERS,
                            onAddClick = {
                                pendingDraft = null
                                showAddDialog = true
                            },
                            onSearchQueryChange = { discoverViewModel.updateQuery(it) },
                            onSearchSubmit = {
                                currentTab = AppTab.DISCOVER
                                discoverViewModel.submitSearch()
                            },
                            onSyncClick = libraryViewModel::syncChannel,
                            onSettingsClick = { showSettings = true },
                            onCrashClick = { if (CrashLogger.isEnabled) showCrashLog = true }
                        )

                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            // Floating rounded-pill Navigation Rail (matching reference screenshots 2 & 3)
                            if (useRail && !isFullPlayerOpen) {
                                VyseFloatingRail(
                                    currentTab = currentTab,
                                    onSelectTab = {
                                        currentTab = it
                                        if (it == AppTab.LIBRARY && libraryTab == LibraryShelfTab.NOW_PLAYING && !libraryState.playerState.hasActiveItem) {
                                            libraryTab = LibraryShelfTab.CHANNEL
                                        }
                                    },
                                    onSettingsClick = { showSettings = true },
                                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 16.dp)
                                )
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                tabContent(useRail, Modifier.fillMaxSize())
                            }
                        }
                    }

                    // Subtle dark edge fade purely for legibility under floating bars.
                    if (!isFullPlayerOpen && (showMiniPlayer || !useRail)) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(if (useRail) 96.dp else if (showMiniPlayer) 180.dp else 108.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Transparent,
                                            RelayColors.Obsidian.copy(alpha = 0.78f)
                                        )
                                    )
                                )
                        )
                    }

                    // Transfers ExtendedFAB
                    androidx.compose.animation.AnimatedVisibility(
                        visible = currentTab == AppTab.TRANSFERS,
                        enter = if (reducedMotion) fadeIn(tween(RelayMotion.StateMs))
                        else scaleIn(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut), initialScale = 0.92f) +
                            fadeIn(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut)),
                        exit = if (reducedMotion) fadeOut(tween(RelayMotion.StateMs))
                        else scaleOut(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut), targetScale = 0.92f) +
                            fadeOut(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 20.dp, bottom = fabBottomOffset)
                    ) {
                        val fabInteraction = remember { MutableInteractionSource() }
                        ExtendedFloatingActionButton(
                            onClick = {
                                pendingDraft = null
                                showAddDialog = true
                            },
                            interactionSource = fabInteraction,
                            shape = CircleShape,
                            containerColor = RelayColors.Amber,
                            contentColor = RelayColors.OnAmber,
                            elevation = FloatingActionButtonDefaults.elevation(
                                defaultElevation = 6.dp,
                                pressedElevation = 2.dp
                            ),
                            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                            text = { Text("Add Book") },
                            modifier = Modifier.pressFeedback(fabInteraction, pressedScale = 0.96f)
                        )
                    }

                    // Floating Mini Player + Mobile Nav Capsule
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(
                                start = if (useRail) 24.dp else 12.dp,
                                end = if (useRail) 24.dp else 12.dp,
                                bottom = if (useRail) 16.dp else 12.dp
                            )
                    ) {
                        AnimatedVisibility(
                            visible = showMiniPlayer,
                            enter = if (reducedMotion) {
                                fadeIn(tween(RelayMotion.OverlayEnterMs, easing = RelayMotion.EaseOut))
                            } else {
                                slideInVertically(tween(280, easing = RelayMotion.DrawerCurve)) { it / 2 } +
                                    scaleIn(tween(280, easing = RelayMotion.DrawerCurve), initialScale = 0.95f) +
                                    fadeIn(tween(220, easing = RelayMotion.EaseOut))
                            },
                            exit = if (reducedMotion) {
                                fadeOut(tween(160, easing = RelayMotion.EaseOut))
                            } else {
                                slideOutVertically(tween(180, easing = RelayMotion.EaseOut)) { it / 2 } +
                                    scaleOut(tween(160, easing = RelayMotion.EaseOut), targetScale = 0.95f) +
                                    fadeOut(tween(140, easing = RelayMotion.EaseOut))
                            }
                        ) {
                            FloatingMiniPlayerBar(
                                playerState = libraryState.playerState,
                                showForwardSkip = screenWidth >= 400.dp,
                                showTrackSkip = useRail,
                                onOpenPlayer = openPlayer,
                                onTogglePlayPause = libraryViewModel::togglePlayPause,
                                onSkipBy = libraryViewModel::skipBy,
                                onPreviousTrack = libraryViewModel::previousTrack,
                                onNextTrack = libraryViewModel::nextTrack,
                                onClose = libraryViewModel::stopAndClosePlayer,
                                modifier = if (useRail) {
                                    Modifier.widthIn(max = 560.dp).fillMaxWidth()
                                } else {
                                    Modifier.fillMaxWidth()
                                }
                            )
                        }

                        if (!useRail && !isFullPlayerOpen) {
                            Surface(
                                color = RelayColors.FloatingSurface,
                                border = GlassBorder,
                                shape = RoundedCornerShape(32.dp),
                                shadowElevation = 10.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                NavigationBar(
                                    containerColor = Color.Transparent,
                                    contentColor = RelayColors.TextSecondary,
                                    tonalElevation = 0.dp,
                                    windowInsets = WindowInsets(0, 0, 0, 0),
                                    modifier = Modifier.height(72.dp)
                                ) {
                                    AppTab.entries.forEach { tab ->
                                        NavigationBarItem(
                                            selected = currentTab == tab,
                                            onClick = { currentTab = tab },
                                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                                            label = { Text(tab.label, maxLines = 1) },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = RelayColors.AmberBright,
                                                selectedTextColor = RelayColors.AmberBright,
                                                indicatorColor = RelayColors.AmberSoft,
                                                unselectedIconColor = RelayColors.TextTertiary,
                                                unselectedTextColor = RelayColors.TextTertiary
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = snackbarBottomOffset)
                    )
                }
            }
        }

        // Smooth full-screen player sheet rising from / collapsing back to the floating mini player.
        androidx.compose.animation.AnimatedVisibility(
            visible = isFullPlayerOpen,
            enter = if (reducedMotion) {
                fadeIn(tween(220, easing = RelayMotion.EaseOut))
            } else {
                slideInVertically(tween(340, easing = RelayMotion.DrawerCurve)) { it } +
                    scaleIn(tween(340, easing = RelayMotion.DrawerCurve), initialScale = 0.96f) +
                    fadeIn(tween(220, easing = RelayMotion.EaseOut))
            },
            exit = if (reducedMotion) {
                fadeOut(tween(180, easing = RelayMotion.EaseOut))
            } else {
                slideOutVertically(tween(280, easing = RelayMotion.EaseOut)) { it } +
                    scaleOut(tween(260, easing = RelayMotion.EaseOut), targetScale = 0.96f) +
                    fadeOut(tween(220, easing = RelayMotion.EaseOut))
            },
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RelayColors.Obsidian)
            ) {
                libraryState.playerState.currentCoverUrl?.takeIf { it.isNotBlank() }?.let {
                    PlayerBackdrop(coverUrl = it, modifier = Modifier.matchParentSize())
                }
                FullScreenNowPlaying(
                    state = libraryState,
                    onTogglePlayPause = libraryViewModel::togglePlayPause,
                    onSeekTo = libraryViewModel::seekTo,
                    onSkipBy = libraryViewModel::skipBy,
                    onNextTrack = libraryViewModel::nextTrack,
                    onPreviousTrack = libraryViewModel::previousTrack,
                    onSetSpeed = libraryViewModel::setSpeed,
                    onSetSleepTimer = libraryViewModel::setSleepTimer,
                    onExtendSleepTimer = libraryViewModel::extendSleepTimer,
                    onToggleSkipSilence = libraryViewModel::toggleSkipSilence,
                    onToggleVolumeBoost = libraryViewModel::toggleVolumeBoost,
                    onAddBookmarkClick = { showPlayerBookmarkSheet = true },
                    onPlayBook = libraryViewModel::playBook,
                    onJumpToBookmark = libraryViewModel::jumpToBookmark,
                    onDeleteBookmark = libraryViewModel::deleteBookmark,
                    onJumpToChapter = libraryViewModel::jumpToChapter,
                    onJumpToHistoryEvent = libraryViewModel::jumpToHistoryEvent,
                    onClearHistory = libraryViewModel::clearListenHistory,
                    onFetchChapters = libraryViewModel::fetchChaptersForBook,
                    onExtractM4bChapters = libraryViewModel::extractM4bChaptersForBook,
                    onSaveChapters = libraryViewModel::saveChapters,
                    onRemoveFromQueue = libraryViewModel::removeFromQueue,
                    onMoveQueueItem = libraryViewModel::moveQueueItem,
                    onClearQueue = libraryViewModel::clearQueue,
                    onCollapse = { isPlayerExpanded = false }
                )
            }
        }
    }
}

@Composable
private fun VyseTopBar(
    isWide: Boolean,
    searchQuery: String,
    isSyncing: Boolean,
    showCrashUi: Boolean,
    showAddButton: Boolean,
    onAddClick: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onSyncClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onCrashClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Brand badge + serif wordmark ("SR  StreamRelay.")
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(RelayColors.Amber)
            ) {
                Text(
                    text = "S",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Medium,
                        fontSize = 18.sp
                    ),
                    color = RelayColors.OnAmber
                )
            }
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = RelayColors.TextPrimary)) { append("Relay") }
                    withStyle(SpanStyle(color = RelayColors.Amber)) { append(".") }
                },
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = FontFamily.Serif,
                    fontSize = 22.sp
                )
            )
        }

        if (isWide) {
            // Full-width pill search bar matching Vyse screenshots
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(RelayColors.SurfaceCard)
                    .border(GlassBorder, CircleShape)
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = RelayColors.TextTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Titles and authors",
                                style = MaterialTheme.typography.bodyMedium,
                                color = RelayColors.TextTertiary,
                                maxLines = 1
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = RelayColors.TextPrimary),
                            cursorBrush = SolidColor(RelayColors.Amber),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Clear search",
                            tint = RelayColors.TextTertiary,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable { onSearchQueryChange("") }
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        // Right circular utility buttons
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showAddButton) {
                IconButton(
                    onClick = onAddClick,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(RelayColors.AmberSoft)
                        .border(GlassBorder, CircleShape)
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "Add book by magnet or .torrent",
                        tint = RelayColors.AmberBright,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (isSyncing) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(RelayColors.SurfaceCard)
                        .border(GlassBorder, CircleShape)
                ) {
                    CircularProgressIndicator(
                        color = RelayColors.Amber,
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
            } else {
                IconButton(
                    onClick = onSyncClick,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(RelayColors.SurfaceCard)
                        .border(GlassBorder, CircleShape)
                ) {
                    Icon(
                        Icons.Filled.Sync,
                        contentDescription = "Sync Telegram channel",
                        tint = RelayColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            IconButton(
                onClick = onSettingsClick,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(RelayColors.SurfaceCard)
                    .border(GlassBorder, CircleShape)
            ) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = RelayColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (CrashLogger.isEnabled) {
                Box {
                    IconButton(
                        onClick = onCrashClick,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(RelayColors.SurfaceCard)
                            .border(GlassBorder, CircleShape)
                    ) {
                        Icon(
                            Icons.Filled.BugReport,
                            contentDescription = "Debug log",
                            tint = if (showCrashUi) RelayColors.Coral else RelayColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (showCrashUi) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(RelayColors.Coral)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VyseFloatingRail(
    currentTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = RelayColors.SurfaceBase,
        border = GlassBorder,
        shape = RoundedCornerShape(40.dp),
        modifier = modifier
            .width(86.dp)
            .wrapContentHeight()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp)
        ) {
            AppTab.entries.forEach { tab ->
                val selected = currentTab == tab
                RailPillItem(
                    label = tab.label,
                    icon = tab.icon,
                    selected = selected,
                    onClick = { onSelectTab(tab) }
                )
            }
            RailPillItem(
                label = "Settings",
                icon = Icons.Filled.Settings,
                selected = false,
                onClick = onSettingsClick
            )
        }
    }
}

@Composable
private fun RailPillItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val bg = if (selected) RelayColors.AmberSoft else Color.Transparent
    val iconColor = if (selected) RelayColors.AmberBright else RelayColors.TextSecondary
    val textColor = if (selected) RelayColors.AmberBright else RelayColors.TextTertiary
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(interaction, pressedScale = 0.94f)
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp)
    ) {
        if (selected) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(RelayColors.Amber)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = RelayColors.OnAmber,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconColor,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FloatingMiniPlayerBar(
    playerState: PlayerState,
    showForwardSkip: Boolean,
    showTrackSkip: Boolean,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipBy: (Long) -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()
    val dismissDistancePx = remember(density) { with(density) { 120.dp.toPx() } }
    val dismissExitPx = remember(density) { with(density) { 420.dp.toPx() } }
    val flickVelocityPx = remember(density) { with(density) { 750.dp.toPx() } }
    val dragOffsetX = remember { Animatable(0f) }

    val progress = if (playerState.durationMs > 0L) {
        (playerState.positionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val backSec = playerState.skipBackSeconds
    val fwdSec = playerState.skipForwardSeconds
    val subtitle = when {
        playerState.isBuffering -> "Buffering…"
        playerState.durationMs > 0L -> {
            val remaining = (playerState.durationMs - playerState.positionMs).coerceAtLeast(0L)
            "${formatTimestamp(playerState.positionMs)} · -${formatTimestamp(remaining)}"
        }
        else -> playerState.currentTrackTitle.ifBlank { playerState.currentBookAuthor }
    }
    val subtitleColor = if (playerState.isBuffering) RelayColors.Amber else RelayColors.TextSecondary

    val cardInteraction = remember { MutableInteractionSource() }
    val playInteraction = remember { MutableInteractionSource() }

    Surface(
        color = RelayColors.FloatingSurface,
        border = GlassBorder,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 12.dp,
        modifier = modifier
            .graphicsLayer {
                val x = dragOffsetX.value
                translationX = x
                val fade = (abs(x) / (dismissDistancePx * 2.2f)).coerceIn(0f, 0.55f)
                alpha = 1f - fade
            }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    scope.launch { dragOffsetX.snapTo(dragOffsetX.value + delta) }
                },
                onDragStopped = { velocity ->
                    val current = dragOffsetX.value
                    val shouldDismiss = abs(current) > dismissDistancePx ||
                        (abs(velocity) > flickVelocityPx && sign(velocity) == sign(current))
                    if (shouldDismiss) {
                        val target = if (current >= 0f) dismissExitPx else -dismissExitPx
                        dragOffsetX.animateTo(
                            targetValue = target,
                            animationSpec = tween(RelayMotion.ExitMs, easing = RelayMotion.EaseOut)
                        )
                        onClose()
                        dragOffsetX.snapTo(0f)
                    } else {
                        dragOffsetX.animateTo(
                            targetValue = 0f,
                            initialVelocity = velocity,
                            animationSpec = RelayMotion.gestureSpring()
                        )
                    }
                }
            )
            .pressFeedback(cardInteraction, pressedScale = 0.985f)
            .clip(RoundedCornerShape(20.dp))
            .clickable(interactionSource = cardInteraction, indication = null, onClick = onOpenPlayer)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                CoverImage(
                    url = playerState.currentCoverUrl,
                    contentDescription = playerState.currentBookTitle,
                    cornerRadius = 10.dp,
                    iconSize = 20.dp,
                    decodeSizePx = 180,
                    showBorder = false,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playerState.currentBookTitle.ifBlank { "Audiobook" },
                        style = MaterialTheme.typography.titleSmall,
                        color = RelayColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (showTrackSkip && playerState.trackCount > 1) {
                    IconButton(onClick = onPreviousTrack, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.SkipPrevious,
                            contentDescription = "Previous track",
                            tint = RelayColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(onClick = { onSkipBy(-backSec * 1_000L) }, modifier = Modifier.size(40.dp)) {
                    SkipBackGlyph(seconds = backSec, iconSize = 22.dp, tint = RelayColors.TextPrimary)
                }

                FilledTonalIconButton(
                    onClick = onTogglePlayPause,
                    interactionSource = playInteraction,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = RelayColors.Amber,
                        contentColor = RelayColors.OnAmber
                    ),
                    modifier = Modifier
                        .size(40.dp)
                        .pressFeedback(playInteraction, pressedScale = 0.92f)
                ) {
                    if (playerState.isBuffering && !playerState.isPlaying) {
                        CircularProgressIndicator(
                            color = RelayColors.OnAmber,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        AnimatedContent(
                            targetState = playerState.isPlaying,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(120)) togetherWith fadeOut(tween(100))
                                } else {
                                    (scaleIn(tween(140, easing = RelayMotion.EaseOut), initialScale = 0.85f) +
                                        fadeIn(tween(140, easing = RelayMotion.EaseOut))) togetherWith
                                        (scaleOut(tween(100, easing = RelayMotion.EaseOut), targetScale = 0.85f) +
                                            fadeOut(tween(100, easing = RelayMotion.EaseOut)))
                                }
                            },
                            label = "mini_play_icon"
                        ) { playing ->
                            Icon(
                                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playing) "Pause" else "Play",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                if (showForwardSkip) {
                    IconButton(onClick = { onSkipBy(fwdSec * 1_000L) }, modifier = Modifier.size(40.dp)) {
                        SkipForwardGlyph(seconds = fwdSec, iconSize = 22.dp, tint = RelayColors.TextPrimary)
                    }
                }

                if (showTrackSkip && playerState.trackCount > 1) {
                    IconButton(onClick = onNextTrack, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.SkipNext,
                            contentDescription = "Next track",
                            tint = RelayColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Close player",
                        tint = RelayColors.TextTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            RelayProgressBar(
                progress = progress,
                color = RelayColors.Amber,
                trackColor = RelayColors.SurfaceHighest,
                height = 2.dp
            )
        }
    }
}

@Composable
internal fun SkipBackGlyph(
    seconds: Int,
    iconSize: androidx.compose.ui.unit.Dp,
    tint: Color
) {
    when (seconds) {
        10 -> Icon(Icons.Filled.Replay10, contentDescription = "Back 10s", tint = tint, modifier = Modifier.size(iconSize))
        30 -> Icon(Icons.Filled.Replay30, contentDescription = "Back 30s", tint = tint, modifier = Modifier.size(iconSize))
        else -> Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Replay, contentDescription = "Back ${seconds}s", tint = tint, modifier = Modifier.size(iconSize))
            Text(
                text = seconds.toString(),
                style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 9.sp, lineHeight = 9.sp),
                color = tint,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
internal fun SkipForwardGlyph(
    seconds: Int,
    iconSize: androidx.compose.ui.unit.Dp,
    tint: Color
) {
    when (seconds) {
        10 -> Icon(Icons.Filled.Forward10, contentDescription = "Forward 10s", tint = tint, modifier = Modifier.size(iconSize))
        30 -> Icon(Icons.Filled.Forward30, contentDescription = "Forward 30s", tint = tint, modifier = Modifier.size(iconSize))
        else -> Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Filled.Replay,
                contentDescription = "Forward ${seconds}s",
                tint = tint,
                modifier = Modifier.size(iconSize).graphicsLayer { scaleX = -1f }
            )
            Text(
                text = seconds.toString(),
                style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 9.sp, lineHeight = 9.sp),
                color = tint,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}
