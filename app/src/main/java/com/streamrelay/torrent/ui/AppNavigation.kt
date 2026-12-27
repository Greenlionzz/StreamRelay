package com.streamrelay.torrent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.ui.discover.DiscoverScreen
import com.streamrelay.torrent.ui.discover.DiscoverViewModel
import com.streamrelay.torrent.ui.discover.PendingTransferDraft
import com.streamrelay.torrent.ui.library.LibraryScreen
import com.streamrelay.torrent.ui.library.LibraryShelfTab
import com.streamrelay.torrent.ui.library.LibraryViewModel
import com.streamrelay.torrent.ui.rss.RssScreen
import com.streamrelay.torrent.ui.rss.RssViewModel
import kotlinx.coroutines.launch

enum class AppTab(val label: String, val icon: ImageVector) {
    DISCOVER("Discover", Icons.Filled.Explore),
    LIBRARY("Library", Icons.Filled.LibraryBooks),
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
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showCrashLog by remember { mutableStateOf(false) }

    LaunchedEffect(mainState.errorBanner) {
        mainState.errorBanner?.let {
            snackbarHostState.showSnackbar(it)
            mainViewModel.clearError()
        }
    }

    if (showCrashLog) {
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
            hasUnseenCrash = hasUnseenCrash,
            onOpenCrashLog = { showCrashLog = true },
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
    var showSettings by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDraft by remember { mutableStateOf<PendingTransferDraft?>(null) }

    // Incoming magnet: or .torrent intent jumps straight to Transfers + AddTorrentDialog
    LaunchedEffect(mainState.pendingSourceUri) {
        if (mainState.pendingSourceUri != null) {
            currentTab = AppTab.TRANSFERS
            pendingDraft = null
            showAddDialog = true
        }
    }

    if (showSettings) {
        SettingsDialog(
            prefs = mainState.prefs,
            channels = mainState.channels,
            onSaveSources = mainViewModel::saveSources,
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
            channels = mainState.channels,
            defaultChatId = mainState.prefs.defaultChatId,
            defaultThreshold = mainState.prefs.defaultThresholdPercent,
            defaultChunkMb = mainState.prefs.defaultChunkSizeMb,
            defaultDeleteChunks = mainState.prefs.deleteChunksAfterUpload,
            onRefreshChannels = mainViewModel::refreshChannels,
            onCreateChannel = mainViewModel::createPrivateChannel,
            onPickTorrentUri = mainViewModel::copyTorrentToCache,
            onDismiss = {
                showAddDialog = false
                pendingDraft = null
                mainViewModel.consumePendingSource()
            },
            onConfirm = { uri, isFile, chatId, threshold, chunkMb, deleteChunks ->
                val linked = pendingDraft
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
                    linkedBook = linked
                )
                currentTab = AppTab.TRANSFERS
            }
        )
    }

    // Shared source-results dialog when invoked from Library or RSS tabs
    if (currentTab != AppTab.DISCOVER && discoverState.sourceBundle != null) {
        com.streamrelay.torrent.ui.discover.SourceResultsDialog(
            bundle = discoverState.sourceBundle!!,
            isSearching = discoverState.isSearchingSources,
            resolvingUrl = discoverState.resolvingResultUrl,
            error = discoverState.sourceError,
            onSelect = { result ->
                discoverViewModel.selectSourceResult(result) { draft ->
                    pendingDraft = draft
                    showAddDialog = true
                }
            },
            onDismiss = discoverViewModel::dismissSources
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("StreamRelay") },
                actions = {
                    if (libraryState.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        IconButton(onClick = libraryViewModel::syncChannel) {
                            Icon(Icons.Filled.Sync, contentDescription = "Sync Telegram channel")
                        }
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                    IconButton(onClick = { showCrashLog = true }) {
                        Icon(Icons.Filled.BugReport, contentDescription = "Crash & debug log")
                    }
                }
            )
        },
        floatingActionButton = {
            if (currentTab == AppTab.TRANSFERS) {
                ExtendedFloatingActionButton(
                    onClick = {
                        pendingDraft = null
                        showAddDialog = true
                    },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Add Torrent") }
                )
            }
        },
        bottomBar = {
            Column {
                if (libraryState.playerState.hasActiveItem &&
                    !(currentTab == AppTab.LIBRARY && libraryTab == LibraryShelfTab.NOW_PLAYING)
                ) {
                    MiniPlayerBar(
                        playerState = libraryState.playerState,
                        onOpenPlayer = {
                            libraryTab = LibraryShelfTab.NOW_PLAYING
                            currentTab = AppTab.LIBRARY
                        },
                        onTogglePlayPause = libraryViewModel::togglePlayPause
                    )
                }
                NavigationBar {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (hasUnseenCrash) {
                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    CrashBannerCard(onClick = { showCrashLog = true })
                }
            }

            when (currentTab) {
                AppTab.DISCOVER -> {
                    DiscoverScreen(
                        state = discoverState,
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
                        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        onConsumeFeedback = discoverViewModel::consumeFeedback
                    )
                }

                AppTab.LIBRARY -> {
                    LibraryScreen(
                        state = libraryState,
                        selectedTab = libraryTab,
                        onSelectTab = { libraryTab = it },
                        onPlayBook = libraryViewModel::playBook,
                        onTogglePlayPause = libraryViewModel::togglePlayPause,
                        onSeekTo = libraryViewModel::seekTo,
                        onSkipBy = libraryViewModel::skipBy,
                        onNextTrack = libraryViewModel::nextTrack,
                        onPreviousTrack = libraryViewModel::previousTrack,
                        onSetSpeed = libraryViewModel::setSpeed,
                        onSetSleepTimer = libraryViewModel::setSleepTimer,
                        onMoveShelf = libraryViewModel::moveShelf,
                        onDeleteBook = libraryViewModel::deleteBook,
                        onAddBookmark = libraryViewModel::addBookmark,
                        onJumpToBookmark = { mark ->
                            libraryViewModel.jumpToBookmark(mark)
                            libraryTab = LibraryShelfTab.NOW_PLAYING
                        },
                        onDeleteBookmark = libraryViewModel::deleteBookmark,
                        onFindMagnet = { book ->
                            discoverViewModel.searchSources(title = book.title, author = book.author)
                        },
                        onSyncChannel = libraryViewModel::syncChannel,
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
                        onTransferMagnet = { item ->
                            val magnet = item.magnetUri ?: return@RssScreen
                            rssViewModel.markRead(item.id)
                            pendingDraft = PendingTransferDraft(
                                magnetUri = magnet,
                                title = item.title,
                                summary = item.summary
                            )
                            showAddDialog = true
                        },
                        onSearchSources = { item ->
                            discoverViewModel.searchSources(title = item.title)
                        },
                        onSaveWantToRead = rssViewModel::saveToWantToRead,
                        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        onConsumeMessage = rssViewModel::consumeMessage
                    )
                }

                AppTab.TRANSFERS -> {
                    if (mainState.tasks.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "No active torrent streams",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Find an audiobook in Discover or tap Add Torrent.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(mainState.tasks, key = { it.id }) { task ->
                                TorrentTaskCard(
                                    task = task,
                                    live = mainState.liveProgress[task.id],
                                    onPause = { mainViewModel.pauseTorrent(task.id) },
                                    onResume = { mainViewModel.resumeTorrent(task.id) },
                                    onCancel = { mainViewModel.cancelTorrent(task.id) },
                                    onDelete = { mainViewModel.deleteTask(task.id) }
                                )
                            }
                            item { Spacer(Modifier.height(72.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerBar(
    playerState: PlayerState,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    val progress = if (playerState.durationMs > 0L) {
        (playerState.positionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPlayer)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (!playerState.currentCoverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = playerState.currentCoverUrl,
                            contentDescription = playerState.currentBookTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Filled.Headphones, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playerState.currentBookTitle.ifBlank { "Audiobook" },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = playerState.currentTrackTitle.ifBlank { playerState.currentBookAuthor },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        if (playerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playerState.isPlaying) "Pause" else "Play"
                    )
                }
            }
        }
    }
}
