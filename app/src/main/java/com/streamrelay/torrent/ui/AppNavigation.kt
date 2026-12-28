package com.streamrelay.torrent.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.ui.discover.DiscoverScreen
import com.streamrelay.torrent.ui.discover.DiscoverViewModel
import com.streamrelay.torrent.ui.discover.PendingTransferDraft
import com.streamrelay.torrent.ui.discover.SourceResultsSheet
import com.streamrelay.torrent.ui.library.LibraryScreen
import com.streamrelay.torrent.ui.library.LibraryShelfTab
import com.streamrelay.torrent.ui.library.LibraryViewModel
import com.streamrelay.torrent.ui.library.PlayerBackdrop
import com.streamrelay.torrent.ui.library.formatTimestamp
import com.streamrelay.torrent.ui.rss.RssScreen
import com.streamrelay.torrent.ui.rss.RssViewModel
import com.streamrelay.torrent.ui.theme.CoverImage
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
    var previousTabBeforePlayer by remember { mutableStateOf<Pair<AppTab, LibraryShelfTab>?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDraft by remember { mutableStateOf<PendingTransferDraft?>(null) }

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
            onSavePlaybackSettings = mainViewModel::savePlaybackSettings,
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

    if (currentTab != AppTab.DISCOVER && discoverState.sourceBundle != null) {
        SourceResultsSheet(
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

    val isFullPlayerOpen = currentTab == AppTab.LIBRARY &&
        libraryTab == LibraryShelfTab.NOW_PLAYING &&
        libraryState.playerState.hasActiveItem
    val showMiniPlayer = libraryState.playerState.hasActiveItem && !isFullPlayerOpen

    val topActions: @Composable () -> Unit = {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(end = 12.dp)
        ) {
            if (libraryState.isSyncing) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(RelayColors.SurfaceCard),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = RelayColors.Amber,
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
            } else {
                FilledTonalIconButton(
                    onClick = libraryViewModel::syncChannel,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = RelayColors.SurfaceCard,
                        contentColor = RelayColors.TextPrimary
                    ),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Filled.Sync,
                        contentDescription = "Sync Telegram channel",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            FilledTonalIconButton(
                onClick = { showSettings = true },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = RelayColors.SurfaceCard,
                    contentColor = RelayColors.TextPrimary
                ),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "Settings",
                    modifier = Modifier.size(20.dp)
                )
            }
            if (CrashLogger.isEnabled) {
                Box {
                    FilledTonalIconButton(
                        onClick = { showCrashLog = true },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = RelayColors.SurfaceCard,
                            contentColor = if (showCrashUi) RelayColors.Coral else RelayColors.TextSecondary
                        ),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Filled.BugReport,
                            contentDescription = "Crash & debug log",
                            modifier = Modifier.size(20.dp)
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

    val tabContent: @Composable (Modifier) -> Unit = { mod ->
        Column(modifier = mod) {
            if (showCrashUi) {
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
                            slideInVertically(tween(RelayMotion.TabSwapMs, easing = RelayMotion.EaseOut)) { it / 40 }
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
                            onToggleSkipSilence = libraryViewModel::toggleSkipSilence,
                            onToggleVolumeBoost = libraryViewModel::toggleVolumeBoost,
                            onCollapsePlayer = {
                                val prev = previousTabBeforePlayer
                                previousTabBeforePlayer = null
                                if (prev != null && !(prev.first == AppTab.LIBRARY && prev.second == LibraryShelfTab.NOW_PLAYING)) {
                                    currentTab = prev.first
                                    libraryTab = prev.second
                                } else {
                                    libraryTab = if (libraryState.channelBooks.isNotEmpty()) {
                                        LibraryShelfTab.CHANNEL
                                    } else {
                                        LibraryShelfTab.WANT_TO_READ
                                    }
                                }
                            },
                            onMoveShelf = libraryViewModel::moveShelf,
                            onDeleteBook = libraryViewModel::deleteBook,
                            onDeleteBookFromChannel = libraryViewModel::deleteBookFromChannel,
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
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            onConsumeMessage = rssViewModel::consumeMessage
                        )
                    }

                    AppTab.TRANSFERS -> {
                        val bottomInset = LocalFloatingBottomInset.current
                        if (mainState.tasks.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = 24.dp, end = 24.dp, bottom = bottomInset),
                                contentAlignment = Alignment.Center
                            ) {
                                RelayEmptyState(
                                    icon = Icons.Filled.SwapVert,
                                    title = "No active torrent streams",
                                    subtitle = "Find an audiobook in Discover or tap Add Torrent."
                                )
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 360.dp),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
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
                                        onPause = { mainViewModel.pauseTorrent(task.id) },
                                        onResume = { mainViewModel.resumeTorrent(task.id) },
                                        onCancel = { mainViewModel.cancelTorrent(task.id) },
                                        onDelete = { mainViewModel.deleteTask(task.id) },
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .glassBackground()
    ) {
        val screenWidth = maxWidth
        val useRail = screenWidth >= 840.dp
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        // How tall the floating chrome at the bottom is, so scrolling content clears it cleanly.
        val floatingChromeHeight = when {
            useRail && showMiniPlayer -> 68.dp + 16.dp
            useRail -> 0.dp
            showMiniPlayer -> 68.dp + 8.dp + 72.dp + 12.dp
            else -> 72.dp + 12.dp
        }
        val floatingBottomInset = navBarBottom + floatingChromeHeight + 20.dp

        val fabTargetOffset = when {
            useRail && showMiniPlayer -> 88.dp
            useRail -> 16.dp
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
                useRail -> 16.dp
                showMiniPlayer -> 168.dp
                else -> 92.dp
            },
            animationSpec = RelayMotion.settleSpring(),
            label = "snackbar_offset"
        )

        // Album-art atmosphere strictly behind the full-screen Now Playing player.
        if (isFullPlayerOpen) {
            libraryState.playerState.currentCoverUrl?.takeIf { it.isNotBlank() }?.let {
                PlayerBackdrop(coverUrl = it, modifier = Modifier.matchParentSize())
            }
        }

        CompositionLocalProvider(LocalFloatingBottomInset provides floatingBottomInset) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail) {
                    NavigationRail(
                        containerColor = RelayColors.SurfaceBase,
                        contentColor = RelayColors.TextSecondary,
                        header = {
                            Box(
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .padding(top = 12.dp, bottom = 12.dp)
                            ) {
                                Text(
                                    buildAnnotatedString {
                                        withStyle(SpanStyle(color = RelayColors.TextPrimary)) { append("S") }
                                        withStyle(SpanStyle(color = RelayColors.Amber)) { append("R") }
                                    },
                                    style = MaterialTheme.typography.headlineSmall
                                )
                            }
                        },
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.height(8.dp))
                        AppTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = RelayColors.OnAmber,
                                    selectedTextColor = RelayColors.Amber,
                                    indicatorColor = RelayColors.Amber,
                                    unselectedIconColor = RelayColors.TextTertiary,
                                    unselectedTextColor = RelayColors.TextTertiary
                                )
                            )
                        }
                    }
                }

                // Content + true floating overlays live in one Box so lists scroll behind floating chrome.
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Scaffold(
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets.statusBars,
                        topBar = {
                            if (!isFullPlayerOpen) {
                                TopAppBar(
                                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                                    title = {
                                        if (useRail) {
                                            Text(
                                                text = currentTab.label,
                                                color = RelayColors.TextPrimary,
                                                style = MaterialTheme.typography.headlineSmall
                                            )
                                        } else {
                                            Text(
                                                buildAnnotatedString {
                                                    withStyle(SpanStyle(color = RelayColors.TextPrimary)) { append("Stream") }
                                                    withStyle(SpanStyle(color = RelayColors.Amber)) { append("Relay") }
                                                },
                                                style = MaterialTheme.typography.titleLarge
                                            )
                                        }
                                    },
                                    actions = { topActions() }
                                )
                            }
                        }
                    ) { padding ->
                        tabContent(
                            Modifier
                                .fillMaxSize()
                                .padding(padding)
                        )
                    }

                    // Subtle dark edge fade purely for legibility under floating bars (zero blur).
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
                                            RelayColors.Obsidian.copy(alpha = 0.72f)
                                        )
                                    )
                                )
                        )
                    }

                    // Transfers ExtendedFAB floating smoothly above the mini player / nav bar.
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
                            .padding(end = 16.dp, bottom = fabBottomOffset)
                    ) {
                        val fabInteraction = remember { MutableInteractionSource() }
                        ExtendedFloatingActionButton(
                            onClick = {
                                pendingDraft = null
                                showAddDialog = true
                            },
                            interactionSource = fabInteraction,
                            shape = RoundedCornerShape(16.dp),
                            containerColor = RelayColors.Amber,
                            contentColor = RelayColors.OnAmber,
                            elevation = FloatingActionButtonDefaults.elevation(
                                defaultElevation = 6.dp,
                                pressedElevation = 2.dp
                            ),
                            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                            text = { Text("Add Torrent") },
                            modifier = Modifier.pressFeedback(fabInteraction, pressedScale = 0.96f)
                        )
                    }

                    // Floating Mini Player + Mobile Nav Capsule overlaid above scrolling content.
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
                                slideInVertically(
                                    tween(RelayMotion.OverlayEnterMs, easing = RelayMotion.EaseOut)
                                ) { it / 2 } +
                                    scaleIn(
                                        tween(RelayMotion.OverlayEnterMs, easing = RelayMotion.EaseOut),
                                        initialScale = 0.95f
                                    ) +
                                    fadeIn(tween(RelayMotion.OverlayEnterMs, easing = RelayMotion.EaseOut))
                            },
                            exit = if (reducedMotion) {
                                fadeOut(tween(RelayMotion.ExitMs, easing = RelayMotion.EaseOut))
                            } else {
                                slideOutVertically(
                                    tween(RelayMotion.ExitMs, easing = RelayMotion.EaseOut)
                                ) { it / 2 } +
                                    scaleOut(
                                        tween(RelayMotion.ExitMs, easing = RelayMotion.EaseOut),
                                        targetScale = 0.95f
                                    ) +
                                    fadeOut(tween(RelayMotion.ExitMs, easing = RelayMotion.EaseOut))
                            }
                        ) {
                            FloatingMiniPlayerBar(
                                playerState = libraryState.playerState,
                                showForwardSkip = screenWidth >= 400.dp,
                                showTrackSkip = useRail,
                                onOpenPlayer = {
                                    previousTabBeforePlayer = currentTab to libraryTab
                                    libraryTab = LibraryShelfTab.NOW_PLAYING
                                    currentTab = AppTab.LIBRARY
                                },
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

                        if (!useRail) {
                            Surface(
                                color = RelayColors.FloatingSurface,
                                border = BorderStroke(1.dp, RelayColors.FloatingHairline),
                                shape = RoundedCornerShape(28.dp),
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
                                            label = { Text(tab.label) },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = RelayColors.OnAmber,
                                                selectedTextColor = RelayColors.Amber,
                                                indicatorColor = RelayColors.Amber,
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
        border = BorderStroke(1.dp, RelayColors.FloatingHairline),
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
                    cornerRadius = 12.dp,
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
                    IconButton(
                        onClick = onPreviousTrack,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Filled.SkipPrevious,
                            contentDescription = "Previous track",
                            tint = RelayColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { onSkipBy(-backSec * 1_000L) },
                    modifier = Modifier.size(40.dp)
                ) {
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
                    IconButton(
                        onClick = { onSkipBy(fwdSec * 1_000L) },
                        modifier = Modifier.size(40.dp)
                    ) {
                        SkipForwardGlyph(seconds = fwdSec, iconSize = 22.dp, tint = RelayColors.TextPrimary)
                    }
                }

                if (showTrackSkip && playerState.trackCount > 1) {
                    IconButton(
                        onClick = onNextTrack,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Filled.SkipNext,
                            contentDescription = "Next track",
                            tint = RelayColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(40.dp)
                ) {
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
                height = 3.dp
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
