package com.streamrelay.torrent.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Precision
import com.streamrelay.torrent.core.player.AudioTrackCodec
import com.streamrelay.torrent.core.player.AudiobookPlaybackService
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkEntity
import com.streamrelay.torrent.ui.ByteFormat
import com.streamrelay.torrent.ui.SkipBackGlyph
import com.streamrelay.torrent.ui.SkipForwardGlyph
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.LocalFloatingBottomInset
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayEmptyState
import com.streamrelay.torrent.ui.theme.RelayMotion
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.RelayProgressBar
import com.streamrelay.torrent.ui.theme.RelaySectionHeader
import com.streamrelay.torrent.ui.theme.RelayTextField
import com.streamrelay.torrent.ui.theme.pressFeedback
import com.streamrelay.torrent.ui.theme.rememberReducedMotion
import com.streamrelay.torrent.ui.theme.tabular
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    state: LibraryUiState,
    selectedTab: LibraryShelfTab,
    onSelectTab: (LibraryShelfTab) -> Unit,
    onPlayBook: (AudiobookEntity, Int?, Long?) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBy: (Long) -> Unit,
    onNextTrack: () -> Unit,
    onPreviousTrack: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onToggleSkipSilence: () -> Unit,
    onToggleVolumeBoost: () -> Unit,
    onCollapsePlayer: () -> Unit,
    onMoveShelf: (String, String) -> Unit,
    onDeleteBook: (String) -> Unit,
    onDeleteBookFromChannel: (AudiobookEntity) -> Unit,
    onAddBookmark: (String, String) -> Unit,
    onJumpToBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onFindMagnet: (AudiobookEntity) -> Unit,
    onSyncChannel: () -> Unit,
    onShowMessage: (String) -> Unit,
    onConsumeMessage: () -> Unit
) {
    var showBookmarkSheet by remember { mutableStateOf(false) }
    var bookPendingDelete by remember { mutableStateOf<AudiobookEntity?>(null) }

    val requestDelete: (AudiobookEntity) -> Unit = { book ->
        if (book.hasPlayableAudio || !book.taskId.isNullOrBlank()) {
            bookPendingDelete = book
        } else {
            onDeleteBook(book.id)
        }
    }

    LaunchedEffect(state.statusMessage, state.playerState.errorMessage, state.playerState.statusNotice) {
        val msg = state.statusMessage ?: state.playerState.errorMessage ?: state.playerState.statusNotice
        if (msg != null) {
            onShowMessage(msg)
            onConsumeMessage()
        }
    }

    if (showBookmarkSheet) {
        AddBookmarkSheet(
            timestampMs = state.playerState.positionMs,
            onDismiss = { showBookmarkSheet = false },
            onSave = { label, note ->
                showBookmarkSheet = false
                onAddBookmark(label, note)
            }
        )
    }

    bookPendingDelete?.let { target ->
        DeleteBookSheet(
            book = target,
            isBusy = state.isSyncing,
            onDeleteFromChannelAndLibrary = {
                bookPendingDelete = null
                onDeleteBookFromChannel(target)
            },
            onRemoveFromLibraryOnly = {
                bookPendingDelete = null
                onDeleteBook(target.id)
            },
            onDismiss = { bookPendingDelete = null }
        )
    }

    val isFullPlayerActive = selectedTab == LibraryShelfTab.NOW_PLAYING && state.playerState.hasActiveItem
    val bottomInset = LocalFloatingBottomInset.current
    val reducedMotion = rememberReducedMotion()

    Column(modifier = Modifier.fillMaxSize()) {
        // Hide shelf chips during full-screen Now Playing so the player feels truly immersive.
        if (!isFullPlayerActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LibraryShelfTab.entries.forEach { tab ->
                    val count = when (tab) {
                        LibraryShelfTab.NOW_PLAYING -> state.nowPlayingBooks.size
                        LibraryShelfTab.WANT_TO_READ -> state.wantToReadBooks.size
                        LibraryShelfTab.CHANNEL -> state.channelBooks.size
                        LibraryShelfTab.FINISHED -> state.finishedBooks.size
                        LibraryShelfTab.BOOKMARKS -> state.bookmarks.size
                    }
                    val label = if (count > 0) "${tab.label} · $count" else tab.label
                    RelayPillChip(
                        label = label,
                        selected = selectedTab == tab,
                        onClick = { onSelectTab(tab) }
                    )
                }
            }
        }

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                fadeIn(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut)) togetherWith
                    fadeOut(tween(120, easing = RelayMotion.EaseOut))
            },
            label = "library_shelf",
            modifier = Modifier.weight(1f)
        ) { activeTab ->
            when (activeTab) {
                LibraryShelfTab.NOW_PLAYING -> {
                    val otherInProgress = state.nowPlayingBooks.filterNot {
                        state.playerState.hasActiveItem && it.id == state.playerState.currentBookId
                    }
                    val currentId = state.playerState.currentBookId
                    val bookmarksHere = if (state.playerState.hasActiveItem) {
                        state.bookmarks.filter { it.audiobookId == currentId }
                    } else emptyList()
                    val trackCount = state.playerState.trackCount
                    val hasMoreBelow = trackCount > 1 || bookmarksHere.isNotEmpty() || otherInProgress.isNotEmpty()

                    val listState = rememberLazyListState()
                    val scope = rememberCoroutineScope()
                    val density = LocalDensity.current
                    val dismissThresholdPx = remember(density) { with(density) { 112.dp.toPx() } }
                    val dismissExitPx = remember(density) { with(density) { 420.dp.toPx() } }
                    val velocityThreshold = remember(density) { with(density) { 800.dp.toPx() } }
                    val dragOffsetY = remember { Animatable(0f) }

                    val collapseWithAnimation: () -> Unit = {
                        scope.launch {
                            if (reducedMotion) {
                                onCollapsePlayer()
                            } else {
                                dragOffsetY.animateTo(
                                    targetValue = dismissExitPx,
                                    animationSpec = tween(RelayMotion.ExitMs, easing = RelayMotion.EaseOut)
                                )
                                onCollapsePlayer()
                                dragOffsetY.snapTo(0f)
                            }
                        }
                    }

                    val slideDownConnection = remember(state.playerState.hasActiveItem, dismissThresholdPx, velocityThreshold) {
                        object : NestedScrollConnection {
                            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                                if (!state.playerState.hasActiveItem || source != NestedScrollSource.UserInput) {
                                    return Offset.Zero
                                }
                                val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                                val current = dragOffsetY.value
                                if (current > 0f && available.y < 0f) {
                                    val next = (current + available.y).coerceAtLeast(0f)
                                    val consumed = next - current
                                    scope.launch { dragOffsetY.snapTo(next) }
                                    return Offset(0f, consumed)
                                }
                                if (atTop && available.y > 0f) {
                                    val next = (current + available.y * 0.9f).coerceAtLeast(0f)
                                    scope.launch { dragOffsetY.snapTo(next) }
                                    return Offset(0f, available.y)
                                }
                                return Offset.Zero
                            }

                            override suspend fun onPreFling(available: Velocity): Velocity {
                                val current = dragOffsetY.value
                                if (current <= 0f) return Velocity.Zero
                                val flickingBack = available.y < -250f
                                if (!flickingBack && (current >= dismissThresholdPx || available.y >= velocityThreshold)) {
                                    dragOffsetY.animateTo(
                                        targetValue = dismissExitPx,
                                        initialVelocity = available.y.coerceAtLeast(0f),
                                        animationSpec = tween(RelayMotion.ExitMs, easing = RelayMotion.EaseOut)
                                    )
                                    onCollapsePlayer()
                                    dragOffsetY.snapTo(0f)
                                } else {
                                    dragOffsetY.animateTo(
                                        targetValue = 0f,
                                        initialVelocity = available.y,
                                        animationSpec = RelayMotion.gestureSpring()
                                    )
                                }
                                return available
                            }
                        }
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(slideDownConnection)
                            .graphicsLayer {
                                val offset = dragOffsetY.value
                                translationY = offset
                                val progress = (offset / (dismissThresholdPx * 2.8f)).coerceIn(0f, 1f)
                                alpha = 1f - (progress * 0.38f)
                                val scale = 1f - (progress * 0.05f)
                                scaleX = scale
                                scaleY = scale
                            }
                    ) {
                        val playerHeight = if (hasMoreBelow) maxHeight - 80.dp else maxHeight - 32.dp

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = if (state.playerState.hasActiveItem) 0.dp else 8.dp,
                                bottom = if (state.playerState.hasActiveItem) 40.dp else bottomInset
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (state.playerState.hasActiveItem) {
                                item(key = "active_player") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .statusBarsPadding()
                                            .heightIn(min = playerHeight),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        // Clean full-screen modal header row (replaces floating chip row).
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 8.dp, bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            IconButton(
                                                onClick = collapseWithAnimation,
                                                modifier = Modifier.size(44.dp)
                                            ) {
                                                Icon(
                                                    Icons.Filled.KeyboardArrowDown,
                                                    contentDescription = "Minimize player",
                                                    tint = RelayColors.TextPrimary,
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = "Now playing",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = RelayColors.TextSecondary
                                                )
                                                if (state.playerState.trackCount > 1) {
                                                    Text(
                                                        text = "Track ${state.playerState.currentTrackIndex + 1} of ${state.playerState.trackCount}",
                                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                                        color = RelayColors.TextTertiary
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = { showBookmarkSheet = true },
                                                modifier = Modifier.size(44.dp)
                                            ) {
                                                Icon(
                                                    Icons.Filled.BookmarkAdd,
                                                    contentDescription = "Add bookmark",
                                                    tint = RelayColors.Amber,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }

                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f, fill = false),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            FullPlayerHeroCard(
                                                playerState = state.playerState,
                                                maxArtSize = (playerHeight - 96.dp).coerceAtLeast(200.dp),
                                                onTogglePlayPause = onTogglePlayPause,
                                                onSeekTo = onSeekTo,
                                                onSkipBy = onSkipBy,
                                                onNextTrack = onNextTrack,
                                                onPreviousTrack = onPreviousTrack,
                                                onSetSpeed = onSetSpeed,
                                                onSetSleepTimer = onSetSleepTimer,
                                                onToggleSkipSilence = onToggleSkipSilence,
                                                onToggleVolumeBoost = onToggleVolumeBoost
                                            )
                                        }

                                        Spacer(Modifier.height(12.dp))
                                    }
                                }
                            }

                            val activeBook = state.playerState.currentBookId?.let { state.booksById[it] }
                            if (activeBook != null) {
                                val tracks = AudioTrackCodec.decode(activeBook.tracksJson)
                                if (tracks.size > 1) {
                                    item(key = "chapters_header") {
                                        RelaySectionHeader(title = "Chapters", trailing = "${tracks.size}")
                                    }
                                    items(tracks, key = { "${activeBook.id}:ch:${it.fileIndex}" }) { track ->
                                        val idx = tracks.indexOf(track)
                                        val isCurrent = idx == state.playerState.currentTrackIndex
                                        Surface(
                                            color = if (isCurrent) RelayColors.AmberSoft else RelayColors.SurfaceCard,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { onPlayBook(activeBook, idx, 0L) }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = track.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (isCurrent) RelayColors.Amber else RelayColors.TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                RelayBadgePill(
                                                    text = ByteFormat.bytes(track.totalSizeBytes),
                                                    containerColor = if (isCurrent) RelayColors.Amber.copy(alpha = 0.2f) else RelayColors.SurfaceHighest,
                                                    contentColor = if (isCurrent) RelayColors.Amber else RelayColors.TextSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (bookmarksHere.isNotEmpty()) {
                                item(key = "bookmarks_header") {
                                    RelaySectionHeader(title = "Bookmarks", trailing = "${bookmarksHere.size}")
                                }
                                items(bookmarksHere, key = { "bm:${it.id}" }) { mark ->
                                    Surface(
                                        color = RelayColors.SurfaceCard,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onJumpToBookmark(mark) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = mark.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = RelayColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = formatTimestamp(mark.positionMs),
                                                style = MaterialTheme.typography.labelMedium.tabular(),
                                                color = RelayColors.Amber
                                            )
                                        }
                                    }
                                }
                            }

                            if (state.nowPlayingBooks.isEmpty() && !state.playerState.hasActiveItem) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillParentMaxHeight(0.75f)
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        EmptyShelfCard(
                                            icon = Icons.Filled.Headphones,
                                            title = "Nothing playing yet",
                                            subtitle = "Sync your Telegram channel or tap play on any audiobook in your library.",
                                            actionLabel = "Sync Channel",
                                            onAction = onSyncChannel
                                        )
                                    }
                                }
                            } else if (otherInProgress.isNotEmpty()) {
                                item {
                                    RelaySectionHeader(title = "In Progress")
                                }
                                items(otherInProgress, key = { it.id }) { book ->
                                    LibraryBookCard(
                                        book = book,
                                        isActiveInPlayer = state.playerState.hasActiveItem && state.playerState.currentBookId == book.id,
                                        onPlay = { onPlayBook(book, null, null) },
                                        onFindMagnet = { onFindMagnet(book) },
                                        onMarkFinished = { onMoveShelf(book.id, AudiobookEntity.SHELF_FINISHED) },
                                        onDelete = { requestDelete(book) }
                                    )
                                }
                            }
                        }
                    }
                }

                LibraryShelfTab.WANT_TO_READ -> {
                    BookShelfGrid(
                        books = state.wantToReadBooks,
                        activeBookId = state.playerState.currentBookId.takeIf { state.playerState.hasActiveItem },
                        emptyIcon = Icons.Filled.Headphones,
                        emptyTitle = "Want to Read is empty",
                        emptySubtitle = "Save audiobooks from Discover or RSS feeds to keep track of them here.",
                        onPlay = { onPlayBook(it, null, null) },
                        onFindMagnet = onFindMagnet,
                        onMarkFinished = { onMoveShelf(it.id, AudiobookEntity.SHELF_FINISHED) },
                        onDelete = requestDelete
                    )
                }

                LibraryShelfTab.CHANNEL -> {
                    BookShelfGrid(
                        books = state.channelBooks,
                        activeBookId = state.playerState.currentBookId.takeIf { state.playerState.hasActiveItem },
                        emptyIcon = Icons.Filled.CloudSync,
                        emptyTitle = "No uncategorized channel books",
                        emptySubtitle = "Tap Sync Channel to scan your private Telegram channel for uploaded audiobooks.",
                        emptyActionLabel = "Sync Channel",
                        onEmptyAction = onSyncChannel,
                        onPlay = { onPlayBook(it, null, null) },
                        onFindMagnet = onFindMagnet,
                        onMarkFinished = { onMoveShelf(it.id, AudiobookEntity.SHELF_FINISHED) },
                        onDelete = requestDelete
                    )
                }

                LibraryShelfTab.FINISHED -> {
                    BookShelfGrid(
                        books = state.finishedBooks,
                        activeBookId = state.playerState.currentBookId.takeIf { state.playerState.hasActiveItem },
                        emptyIcon = Icons.Filled.CheckCircle,
                        emptyTitle = "No finished audiobooks",
                        emptySubtitle = "Audiobooks you complete or mark finished will appear here.",
                        onPlay = { onPlayBook(it, 0, 0L) },
                        onFindMagnet = onFindMagnet,
                        onMarkFinished = null,
                        onDelete = requestDelete
                    )
                }

                LibraryShelfTab.BOOKMARKS -> {
                    if (state.bookmarks.isEmpty()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(start = 24.dp, end = 24.dp, bottom = bottomInset),
                            contentAlignment = Alignment.Center
                        ) {
                            EmptyShelfCard(
                                icon = Icons.Filled.BookmarkBorder,
                                title = "No bookmarks yet",
                                subtitle = "While listening, tap the bookmark icon on the player to save a timestamped note."
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 320.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomInset),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(state.bookmarks, key = { it.id }) { mark ->
                                val book = state.booksById[mark.audiobookId]
                                Surface(
                                    color = RelayColors.SurfaceCard,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { onJumpToBookmark(mark) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CoverImage(
                                            url = book?.coverUrl,
                                            contentDescription = book?.title,
                                            cornerRadius = 8.dp,
                                            iconSize = 20.dp,
                                            showBorder = false,
                                            modifier = Modifier.size(width = 48.dp, height = 64.dp)
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = book?.title ?: "Audiobook",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = RelayColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                RelayBadgePill(
                                                    text = "Track ${mark.trackIndex + 1} · ${formatTimestamp(mark.positionMs)}",
                                                    containerColor = RelayColors.AmberSoft,
                                                    contentColor = RelayColors.Amber
                                                )
                                                RelayBadgePill(mark.label)
                                            }
                                            mark.note?.let {
                                                Text(
                                                    text = it,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = RelayColors.TextSecondary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onDeleteBookmark(mark.id) },
                                            modifier = Modifier.size(44.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = "Delete bookmark",
                                                tint = RelayColors.TextTertiary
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
    }
}

/** The cover, blurred and dimmed, drawn behind the whole Now Playing screen. */
@Composable
fun PlayerBackdrop(coverUrl: String, modifier: Modifier = Modifier) {
    val context = LocalPlatformContext.current
    // A tiny decode stretched to full size reads as a blur on every Android version.
    val request = remember(coverUrl, context) {
        ImageRequest.Builder(context)
            .data(coverUrl)
            .size(24)
            .precision(Precision.EXACT)
            .build()
    }
    Box(modifier = modifier) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.75f,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0x800B0C10), Color(0xF00B0C10))))
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullPlayerHeroCard(
    playerState: PlayerState,
    maxArtSize: Dp,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBy: (Long) -> Unit,
    onNextTrack: () -> Unit,
    onPreviousTrack: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onToggleSkipSilence: () -> Unit,
    onToggleVolumeBoost: () -> Unit
) {
    val reducedMotion = rememberReducedMotion()
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    val duration = playerState.durationMs.coerceAtLeast(1L)
    val shownPos = if (dragging) dragPos.toLong() else playerState.positionMs.coerceIn(0L, duration)

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 920.dp)
                .fillMaxWidth()
        ) {
            val isWide = maxWidth >= 600.dp

            val artwork: @Composable (Dp) -> Unit = { side ->
                CoverImage(
                    url = playerState.currentCoverUrl,
                    contentDescription = playerState.currentBookTitle,
                    cornerRadius = 16.dp,
                    iconSize = 64.dp,
                    showBorder = false,
                    modifier = Modifier
                        .size(side)
                        .shadow(12.dp, RoundedCornerShape(16.dp))
                )
            }

            val controls: @Composable (Modifier) -> Unit = { mod ->
                Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = playerState.currentBookTitle.ifBlank { "Now Playing" },
                            style = MaterialTheme.typography.headlineSmall,
                            color = RelayColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (playerState.currentBookAuthor.isNotBlank()) {
                            Text(
                                text = playerState.currentBookAuthor,
                                style = MaterialTheme.typography.bodyMedium,
                                color = RelayColors.Amber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (playerState.trackCount > 1 && playerState.currentTrackTitle.isNotBlank()) {
                            Text(
                                text = playerState.currentTrackTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = RelayColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val safeDuration = duration.toFloat().coerceAtLeast(1f)
                        val sliderState = remember {
                            SliderState(value = (shownPos.toFloat() / safeDuration).coerceIn(0f, 1f))
                        }
                        LaunchedEffect(shownPos, safeDuration, dragging) {
                            if (!dragging) {
                                sliderState.value = (shownPos.toFloat() / safeDuration).coerceIn(0f, 1f)
                            }
                        }
                        Slider(
                            state = sliderState,
                            onValueChange = { fraction ->
                                dragging = true
                                dragPos = fraction * safeDuration
                                sliderState.value = fraction
                            },
                            onValueChangeFinished = {
                                onSeekTo(dragPos.toLong())
                                dragging = false
                            },
                            thumb = {
                                Box(
                                    Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(RelayColors.Amber)
                                )
                            },
                            track = {
                                RelayProgressBar(
                                    progress = sliderState.value.coerceIn(0f, 1f),
                                    color = RelayColors.Amber,
                                    height = 4.dp
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                formatTimestamp(shownPos),
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = RelayColors.TextSecondary
                            )
                            if (playerState.isBuffering) {
                                Text(
                                    "Buffering…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = RelayColors.Amber
                                )
                            }
                            Text(
                                "-" + formatTimestamp((playerState.durationMs - shownPos).coerceAtLeast(0L)),
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = RelayColors.TextSecondary
                            )
                        }
                    }

                    val playInteraction = remember { MutableInteractionSource() }
                    val backSec = playerState.skipBackSeconds
                    val fwdSec = playerState.skipForwardSeconds

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(
                            if (isWide) 20.dp else 8.dp,
                            Alignment.CenterHorizontally
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onPreviousTrack, modifier = Modifier.size(44.dp)) {
                            Icon(
                                Icons.Filled.SkipPrevious,
                                contentDescription = "Previous track",
                                tint = RelayColors.TextSecondary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        IconButton(onClick = { onSkipBy(-backSec * 1_000L) }, modifier = Modifier.size(48.dp)) {
                            SkipBackGlyph(seconds = backSec, iconSize = 32.dp, tint = RelayColors.TextPrimary)
                        }
                        FilledIconButton(
                            onClick = onTogglePlayPause,
                            interactionSource = playInteraction,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = RelayColors.Amber,
                                contentColor = RelayColors.OnAmber
                            ),
                            modifier = Modifier
                                .size(72.dp)
                                .pressFeedback(playInteraction, pressedScale = 0.93f)
                        ) {
                            if (playerState.isBuffering && !playerState.isPlaying) {
                                CircularProgressIndicator(
                                    color = RelayColors.OnAmber,
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 3.dp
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
                                    label = "full_play_icon"
                                ) { playing ->
                                    Icon(
                                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (playing) "Pause" else "Play",
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { onSkipBy(fwdSec * 1_000L) }, modifier = Modifier.size(48.dp)) {
                            SkipForwardGlyph(seconds = fwdSec, iconSize = 32.dp, tint = RelayColors.TextPrimary)
                        }
                        IconButton(onClick = onNextTrack, modifier = Modifier.size(44.dp)) {
                            Icon(
                                Icons.Filled.SkipNext,
                                contentDescription = "Next track",
                                tint = RelayColors.TextSecondary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        PlayerMenuChip(
                            label = "Speed ${playerState.playbackSpeed}×",
                            active = kotlin.math.abs(playerState.playbackSpeed - 1f) >= 0.05f,
                            options = listOf(0.75f, 0.9f, 1.0f, 1.1f, 1.25f, 1.5f, 1.75f, 2.0f, 2.25f, 2.5f).map { it to "${it}×" },
                            onSelect = onSetSpeed
                        )
                        val sleeping = playerState.sleepTimerRemainingMs > 0L || playerState.sleepAtTrackEnd
                        val sleepLabel = when {
                            playerState.sleepAtTrackEnd -> "Sleep: track end"
                            playerState.sleepTimerRemainingMs > 0L -> "Sleep ${formatTimestamp(playerState.sleepTimerRemainingMs)}"
                            else -> "Sleep off"
                        }
                        PlayerMenuChip(
                            label = sleepLabel,
                            active = sleeping,
                            options = listOf(
                                0 to "Off",
                                15 to "15 min",
                                30 to "30 min",
                                45 to "45 min",
                                60 to "60 min",
                                AudiobookPlaybackService.SLEEP_END_OF_TRACK to "End of track"
                            ),
                            onSelect = onSetSleepTimer
                        )
                        RelayPillChip(
                            label = "Skip silence",
                            selected = playerState.skipSilenceEnabled,
                            onClick = onToggleSkipSilence,
                            unselectedContainer = RelayColors.SurfaceHigh
                        )
                        RelayPillChip(
                            label = "Boost",
                            selected = playerState.volumeBoostEnabled,
                            onClick = onToggleVolumeBoost,
                            unselectedContainer = RelayColors.SurfaceHigh
                        )
                    }
                }
            }

            if (isWide) {
                val side = minOf(if (maxWidth >= 800.dp) 360.dp else 240.dp, maxArtSize)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    artwork(side)
                    controls(Modifier.weight(1f))
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    artwork(minOf(280.dp, this@BoxWithConstraints.maxWidth - 48.dp))
                    controls(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Pill with a dropdown chevron to visually distinguish menus from boolean toggles. */
@Composable
private fun <T> PlayerMenuChip(
    label: String,
    active: Boolean,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        RelayPillChip(
            label = label,
            selected = active,
            onClick = { expanded = true },
            unselectedContainer = RelayColors.SurfaceHigh,
            trailingContent = {
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun BookShelfGrid(
    books: List<AudiobookEntity>,
    activeBookId: String?,
    emptyIcon: ImageVector,
    emptyTitle: String,
    emptySubtitle: String,
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    onPlay: (AudiobookEntity) -> Unit,
    onFindMagnet: (AudiobookEntity) -> Unit,
    onMarkFinished: ((AudiobookEntity) -> Unit)?,
    onDelete: (AudiobookEntity) -> Unit
) {
    val bottomInset = LocalFloatingBottomInset.current
    if (books.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 24.dp, end = 24.dp, bottom = bottomInset),
            contentAlignment = Alignment.Center
        ) {
            EmptyShelfCard(emptyIcon, emptyTitle, emptySubtitle, emptyActionLabel, onEmptyAction)
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 312.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomInset),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(books, key = { it.id }) { book ->
                LibraryBookCard(
                    book = book,
                    isActiveInPlayer = activeBookId != null && book.id == activeBookId,
                    onPlay = { onPlay(book) },
                    onFindMagnet = { onFindMagnet(book) },
                    onMarkFinished = onMarkFinished?.let { cb -> { cb(book) } },
                    onDelete = { onDelete(book) },
                    modifier = Modifier.animateItem(
                        fadeInSpec = tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut),
                        placementSpec = RelayMotion.settleSpring()
                    )
                )
            }
        }
    }
}

@Composable
private fun LibraryBookCard(
    book: AudiobookEntity,
    isActiveInPlayer: Boolean = false,
    onPlay: () -> Unit,
    onFindMagnet: () -> Unit,
    onMarkFinished: (() -> Unit)?,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = if (book.durationMs > 0L) {
        (book.positionMs.toFloat() / book.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        color = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CoverImage(
                url = book.coverUrl,
                contentDescription = book.title,
                cornerRadius = 10.dp,
                iconSize = 24.dp,
                showBorder = false,
                modifier = Modifier.size(width = 72.dp, height = 100.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = RelayColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = RelayColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when {
                        isActiveInPlayer -> RelayBadgePill(
                            text = "Playing",
                            containerColor = RelayColors.AmberSoft,
                            contentColor = RelayColors.Amber
                        )
                        book.hasPlayableAudio -> RelayBadgePill(
                            text = if (book.totalSizeBytes > 0L) ByteFormat.bytes(book.totalSizeBytes) else "Ready",
                            containerColor = RelayColors.EmeraldSoft,
                            contentColor = RelayColors.Emerald
                        )
                        else -> RelayBadgePill(
                            text = "Queued",
                            containerColor = RelayColors.SurfaceHighest,
                            contentColor = RelayColors.TextSecondary
                        )
                    }
                    if (book.positionMs > 0L && !isActiveInPlayer) {
                        RelayBadgePill(
                            text = formatTimestamp(book.positionMs),
                            containerColor = RelayColors.AmberSoft,
                            contentColor = RelayColors.Amber
                        )
                    }
                }

                if (progress > 0f) {
                    RelayProgressBar(
                        progress = progress,
                        color = RelayColors.Amber,
                        height = 4.dp
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    if (book.hasPlayableAudio) {
                        FilledTonalButton(
                            onClick = onPlay,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = RelayColors.Amber,
                                contentColor = RelayColors.OnAmber
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onFindMagnet,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = RelayColors.AmberSoft,
                                contentColor = RelayColors.Amber
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Find Magnet", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (onMarkFinished != null) {
                        IconButton(onClick = onMarkFinished, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "Mark finished",
                                tint = RelayColors.TextTertiary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Remove",
                            tint = RelayColors.TextTertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyShelfCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val action: (@Composable () -> Unit)? = if (actionLabel != null && onAction != null) {
        {
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RelayColors.Amber,
                    contentColor = RelayColors.OnAmber
                ),
                modifier = Modifier.height(44.dp)
            ) {
                Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(actionLabel)
            }
        }
    } else null

    RelayEmptyState(
        icon = icon,
        title = title,
        subtitle = subtitle,
        action = action
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddBookmarkSheet(
    timestampMs: Long,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Bookmark at ${formatTimestamp(timestampMs)}",
                style = MaterialTheme.typography.titleLarge,
                color = RelayColors.TextPrimary
            )
            RelayTextField(
                value = label,
                onValueChange = { label = it },
                placeholder = "Label (e.g. Favorite quote)",
                modifier = Modifier.fillMaxWidth()
            )
            RelayTextField(
                value = note,
                onValueChange = { note = it },
                placeholder = "Note (optional)",
                singleLine = false,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { onSave(label, note) },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RelayColors.Amber,
                    contentColor = RelayColors.OnAmber
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Save Bookmark")
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DeleteBookSheet(
    book: AudiobookEntity,
    isBusy: Boolean,
    onDeleteFromChannelAndLibrary: () -> Unit,
    onRemoveFromLibraryOnly: () -> Unit,
    onDismiss: () -> Unit
) {
    val partCount = remember(book.tracksJson) {
        AudioTrackCodec.decode(book.tracksJson).sumOf { it.chunks.size }
    }
    val subtitle = when {
        partCount > 1 -> "This will permanently delete all $partCount uploaded parts from your Telegram channel (including any leftover duplicate chunks for this upload)."
        partCount == 1 -> "This will permanently delete the uploaded file from your Telegram channel."
        else -> "This will delete all uploaded messages matching this book from your Telegram channel."
    }

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Delete \"${book.title}\"?",
                style = MaterialTheme.typography.titleLarge,
                color = RelayColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = RelayColors.TextSecondary
            )
            Button(
                enabled = !isBusy,
                onClick = onDeleteFromChannelAndLibrary,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RelayColors.Coral,
                    contentColor = Color(0xFF280505)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (partCount > 1) "Delete All $partCount Parts & Remove" else "Delete from Channel & Remove"
                )
            }
            FilledTonalButton(
                enabled = !isBusy,
                onClick = onRemoveFromLibraryOnly,
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = RelayColors.SurfaceHigh,
                    contentColor = RelayColors.TextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Text("Remove from Library Only")
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
