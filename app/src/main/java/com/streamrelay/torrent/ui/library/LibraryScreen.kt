package com.streamrelay.torrent.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Precision
import com.streamrelay.torrent.core.player.AudioTrack
import com.streamrelay.torrent.core.player.AudioTrackCodec
import com.streamrelay.torrent.core.player.AudiobookPlaybackService
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkEntity
import com.streamrelay.torrent.ui.ByteFormat
import com.streamrelay.torrent.ui.SkipBackGlyph
import com.streamrelay.torrent.ui.SkipForwardGlyph
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.GlassBorder
import com.streamrelay.torrent.ui.theme.LocalFloatingBottomInset
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayEmptyState
import com.streamrelay.torrent.ui.theme.RelayMotion
import com.streamrelay.torrent.ui.theme.RelayProgressBar
import com.streamrelay.torrent.ui.theme.RelayTextField
import com.streamrelay.torrent.ui.theme.pressFeedback
import com.streamrelay.torrent.ui.theme.rememberReducedMotion
import com.streamrelay.torrent.ui.theme.tabular
import kotlinx.coroutines.launch

private enum class LibrarySort(val label: String) {
    RECENT("Recent"),
    TITLE("Title"),
    AUTHOR("Author"),
    PROGRESS("Progress")
}

private fun LibraryShelfTab.displayLabel(): String = when (this) {
    LibraryShelfTab.NOW_PLAYING -> "In progress"
    LibraryShelfTab.CHANNEL -> "Channel"
    LibraryShelfTab.WANT_TO_READ -> "Want to listen"
    LibraryShelfTab.FINISHED -> "Finished"
    LibraryShelfTab.BOOKMARKS -> "Bookmarks"
}

@Composable
fun LibraryScreen(
    state: LibraryUiState,
    selectedTab: LibraryShelfTab,
    isFullPlayerOpen: Boolean = false,
    searchQuery: String = "",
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
    var sortOrder by remember { mutableStateOf(LibrarySort.RECENT) }
    var showShelfMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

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

    if (isFullPlayerOpen && state.playerState.hasActiveItem) {
        FullScreenNowPlaying(
            state = state,
            onTogglePlayPause = onTogglePlayPause,
            onSeekTo = onSeekTo,
            onSkipBy = onSkipBy,
            onNextTrack = onNextTrack,
            onPreviousTrack = onPreviousTrack,
            onSetSpeed = onSetSpeed,
            onSetSleepTimer = onSetSleepTimer,
            onToggleSkipSilence = onToggleSkipSilence,
            onToggleVolumeBoost = onToggleVolumeBoost,
            onAddBookmarkClick = { showBookmarkSheet = true },
            onPlayBook = onPlayBook,
            onJumpToBookmark = onJumpToBookmark,
            onDeleteBookmark = onDeleteBookmark,
            onCollapse = onCollapsePlayer
        )
        return
    }

    val bottomInset = LocalFloatingBottomInset.current
    val normalizedQuery = searchQuery.trim().lowercase()

    val countFor: (LibraryShelfTab) -> Int = { tab ->
        when (tab) {
            LibraryShelfTab.NOW_PLAYING -> state.allBooks.count { it.shelf == AudiobookEntity.SHELF_NOW_PLAYING || it.positionMs > 0L }
            LibraryShelfTab.CHANNEL -> state.channelBooks.size
            LibraryShelfTab.WANT_TO_READ -> state.wantToReadBooks.size
            LibraryShelfTab.FINISHED -> state.finishedBooks.size
            LibraryShelfTab.BOOKMARKS -> state.bookmarks.size
        }
    }

    val rawBooks = remember(state.allBooks, selectedTab) {
        when (selectedTab) {
            LibraryShelfTab.NOW_PLAYING -> state.allBooks.filter {
                it.shelf == AudiobookEntity.SHELF_NOW_PLAYING || it.positionMs > 0L
            }
            LibraryShelfTab.CHANNEL -> state.channelBooks
            LibraryShelfTab.WANT_TO_READ -> state.wantToReadBooks
            LibraryShelfTab.FINISHED -> state.finishedBooks
            LibraryShelfTab.BOOKMARKS -> emptyList()
        }
    }

    val visibleBooks = remember(rawBooks, normalizedQuery, sortOrder) {
        val filtered = if (normalizedQuery.isEmpty()) rawBooks else {
            rawBooks.filter {
                it.title.lowercase().contains(normalizedQuery) ||
                    it.author.lowercase().contains(normalizedQuery)
            }
        }
        when (sortOrder) {
            LibrarySort.RECENT -> filtered.sortedByDescending { maxOf(it.lastPlayedAt ?: 0L, it.addedAt) }
            LibrarySort.TITLE -> filtered.sortedBy { it.title.lowercase() }
            LibrarySort.AUTHOR -> filtered.sortedBy { it.author.lowercase() }
            LibrarySort.PROGRESS -> filtered.sortedByDescending {
                if (it.durationMs > 0L) it.positionMs.toFloat() / it.durationMs.toFloat() else 0f
            }
        }
    }

    val itemCountText = if (selectedTab == LibraryShelfTab.BOOKMARKS) {
        "${state.bookmarks.size} ${if (state.bookmarks.size == 1) "Bookmark" else "Bookmarks"}"
    } else {
        "${visibleBooks.size} ${if (visibleBooks.size == 1) "Book" else "Books"}"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Vyse Library header: Serif "Library" + count | Shelf dropdown + Sort dropdown
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Library",
                    style = MaterialTheme.typography.headlineSmall,
                    color = RelayColors.TextPrimary
                )
                Text(
                    text = itemCountText,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = RelayColors.TextTertiary
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Surface(
                        color = RelayColors.SurfaceCard,
                        border = GlassBorder,
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { showShelfMenu = true }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "${selectedTab.displayLabel()} (${countFor(selectedTab)})",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = RelayColors.TextPrimary,
                                maxLines = 1
                            )
                            Icon(
                                Icons.Filled.UnfoldMore,
                                contentDescription = "Switch shelf",
                                tint = RelayColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showShelfMenu,
                        onDismissRequest = { showShelfMenu = false },
                        containerColor = RelayColors.SurfaceCard,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        val ordered = listOf(
                            LibraryShelfTab.NOW_PLAYING,
                            LibraryShelfTab.CHANNEL,
                            LibraryShelfTab.WANT_TO_READ,
                            LibraryShelfTab.FINISHED,
                            LibraryShelfTab.BOOKMARKS
                        )
                        ordered.forEach { tab ->
                            val isSelected = selectedTab == tab
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "${tab.displayLabel()} (${countFor(tab)})",
                                        style = MaterialTheme.typography.bodyMedium.tabular(),
                                        color = if (isSelected) RelayColors.Amber else RelayColors.TextPrimary
                                    )
                                },
                                onClick = {
                                    showShelfMenu = false
                                    onSelectTab(tab)
                                }
                            )
                        }
                    }
                }

                if (selectedTab != LibraryShelfTab.BOOKMARKS) {
                    Box {
                        Surface(
                            color = RelayColors.SurfaceCard,
                            border = GlassBorder,
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { showSortMenu = true }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = sortOrder.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = RelayColors.TextPrimary,
                                    maxLines = 1
                                )
                                Icon(
                                    Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "Sort books",
                                    tint = RelayColors.TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                            containerColor = RelayColors.SurfaceCard,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            LibrarySort.entries.forEach { option ->
                                val isSelected = sortOrder == option
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (isSelected) RelayColors.Amber else RelayColors.TextPrimary
                                        )
                                    },
                                    onClick = {
                                        showSortMenu = false
                                        sortOrder = option
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                fadeIn(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut)) togetherWith
                    fadeOut(tween(120, easing = RelayMotion.EaseOut))
            },
            label = "library_body",
            modifier = Modifier.weight(1f)
        ) { activeTab ->
            if (activeTab == LibraryShelfTab.BOOKMARKS) {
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
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomInset),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.bookmarks, key = { it.id }) { mark ->
                            val book = state.booksById[mark.audiobookId]
                            BookmarkRowCard(
                                mark = mark,
                                book = book,
                                onClick = { onJumpToBookmark(mark) },
                                onDelete = { onDeleteBookmark(mark.id) }
                            )
                        }
                    }
                }
            } else if (visibleBooks.isEmpty()) {
                val (icon, title, subtitle, actionLabel, action) = when (activeTab) {
                    LibraryShelfTab.CHANNEL -> EmptyMeta(
                        Icons.Filled.CloudSync,
                        "No uncategorized channel books",
                        "Tap Sync Channel to scan your private Telegram channel for uploaded audiobooks.",
                        "Sync Channel",
                        onSyncChannel
                    )
                    LibraryShelfTab.WANT_TO_READ -> EmptyMeta(
                        Icons.Filled.Headphones,
                        "Want to listen is empty",
                        "Save audiobooks from Discover or RSS feeds to keep track of them here.",
                        null,
                        null
                    )
                    LibraryShelfTab.FINISHED -> EmptyMeta(
                        Icons.Filled.CheckCircle,
                        "No finished audiobooks",
                        "Audiobooks you complete or mark finished will appear here.",
                        null,
                        null
                    )
                    else -> EmptyMeta(
                        Icons.Filled.Headphones,
                        "Nothing in progress yet",
                        "Sync your Telegram channel or play any audiobook to see it here.",
                        "Sync Channel",
                        onSyncChannel
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 24.dp, end = 24.dp, bottom = bottomInset),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyShelfCard(icon, title, subtitle, actionLabel, action)
                }
            } else {
                // Pure clean cover grid matching Vyse screenshot 3!
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 156.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomInset),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    items(visibleBooks, key = { it.id }) { book ->
                        VyseCoverGridItem(
                            book = book,
                            onClick = {
                                if (book.hasPlayableAudio) {
                                    onPlayBook(book, null, null)
                                } else {
                                    onFindMagnet(book)
                                }
                            },
                            onRemove = { requestDelete(book) },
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

private data class EmptyMeta(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val actionLabel: String?,
    val action: (() -> Unit)?
)

@Composable
private fun VyseCoverGridItem(
    book: AudiobookEntity,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = if (book.durationMs > 0L) {
        (book.positionMs.toFloat() / book.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val pct = (progress * 100).toInt()
    val subtitle = when {
        progress > 0f && book.author.isNotBlank() -> "${book.author} · $pct%"
        progress > 0f -> "$pct% · ${formatTimestamp(book.positionMs)}"
        book.author.isNotBlank() && !book.hasPlayableAudio -> "${book.author} · Queued"
        book.author.isNotBlank() -> book.author
        book.hasPlayableAudio -> if (book.totalSizeBytes > 0L) ByteFormat.bytes(book.totalSizeBytes) else "Ready"
        else -> "Queued"
    }
    val interaction = remember { MutableInteractionSource() }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .pressFeedback(interaction, pressedScale = 0.96f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            CoverImage(
                url = book.coverUrl,
                contentDescription = book.title,
                cornerRadius = 16.dp,
                iconSize = 36.dp,
                decodeSizePx = 380,
                showBorder = false,
                modifier = Modifier.fillMaxSize()
            )
            // Circular remove "×" overlay in top-right matching Vyse screenshot 3
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0x9E0E0E12))
                    .clickable(onClick = onRemove)
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Remove",
                    tint = RelayColors.TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (progress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    RelayProgressBar(
                        progress = progress,
                        color = RelayColors.Amber,
                        trackColor = Color(0x80101014),
                        height = 3.dp
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleSmall,
                color = RelayColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = RelayColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BookmarkRowCard(
    mark: BookmarkEntity,
    book: AudiobookEntity?,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = RelayColors.SurfaceCard,
        border = GlassBorder,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CoverImage(
                url = book?.coverUrl,
                contentDescription = book?.title,
                cornerRadius = 8.dp,
                iconSize = 20.dp,
                showBorder = false,
                modifier = Modifier.size(width = 48.dp, height = 60.dp)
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
                    if (mark.label.isNotBlank()) RelayBadgePill(mark.label)
                }
                mark.note?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = RelayColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "Delete bookmark",
                    tint = RelayColors.TextTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** The cover, blurred and dimmed, drawn behind the whole Now Playing screen. */
@Composable
fun PlayerBackdrop(coverUrl: String, modifier: Modifier = Modifier) {
    val context = LocalPlatformContext.current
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
            alpha = 0.65f,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0x880B0909), Color(0xCC0C0A0C), Color(0xF50A0A0C))
                    )
                )
        )
    }
}

/**
 * Full-screen Now Playing matching Vyse screenshot 1:
 * Centered top header, split artwork+controls (left) and Chapters/Bookmarks card (right) on tablets,
 * smoothly stacked with slide-down-to-minimize on mobile.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FullScreenNowPlaying(
    state: LibraryUiState,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBy: (Long) -> Unit,
    onNextTrack: () -> Unit,
    onPreviousTrack: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onToggleSkipSilence: () -> Unit,
    onToggleVolumeBoost: () -> Unit,
    onAddBookmarkClick: () -> Unit,
    onPlayBook: (AudiobookEntity, Int?, Long?) -> Unit,
    onJumpToBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onCollapse: () -> Unit
) {
    val playerState = state.playerState
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()
    val dismissThresholdPx = remember(density) { with(density) { 112.dp.toPx() } }
    val dismissExitPx = remember(density) { with(density) { 420.dp.toPx() } }
    val velocityThreshold = remember(density) { with(density) { 800.dp.toPx() } }
    val dragOffsetY = remember { Animatable(0f) }

    val collapseWithAnimation: () -> Unit = {
        scope.launch {
            if (reducedMotion) {
                onCollapse()
            } else {
                dragOffsetY.animateTo(dismissExitPx, tween(RelayMotion.ExitMs, easing = RelayMotion.EaseOut))
                onCollapse()
                dragOffsetY.snapTo(0f)
            }
        }
    }

    val listState = rememberLazyListState()
    val slideDownConnection = remember(dismissThresholdPx, velocityThreshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                val current = dragOffsetY.value
                if (current > 0f && available.y < 0f) {
                    val next = (current + available.y).coerceAtLeast(0f)
                    val consumed = next - current
                    scope.launch { dragOffsetY.snapTo(next) }
                    return Offset(0f, consumed)
                }
                if (atTop && available.y > 0f) {
                    scope.launch { dragOffsetY.snapTo((current + available.y * 0.9f).coerceAtLeast(0f)) }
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
                    onCollapse()
                    dragOffsetY.snapTo(0f)
                } else {
                    dragOffsetY.animateTo(0f, initialVelocity = available.y, animationSpec = RelayMotion.gestureSpring())
                }
                return available
            }
        }
    }

    val activeBook = playerState.currentBookId?.let { state.booksById[it] }
    val tracks = remember(activeBook?.tracksJson) {
        activeBook?.let { AudioTrackCodec.decode(it.tracksJson) }.orEmpty()
    }
    val bookBookmarks = remember(state.bookmarks, playerState.currentBookId) {
        state.bookmarks.filter { it.audiobookId == playerState.currentBookId }
    }
    var panelTab by remember { mutableStateOf(0) } // 0 = Chapters, 1 = Bookmarks

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .nestedScroll(slideDownConnection)
            .graphicsLayer {
                val offset = dragOffsetY.value
                translationY = offset
                val progress = (offset / (dismissThresholdPx * 2.8f)).coerceIn(0f, 1f)
                alpha = 1f - (progress * 0.35f)
                val s = 1f - (progress * 0.04f)
                scaleX = s
                scaleY = s
            }
    ) {
        // Top Header Bar (matching Vyse screenshot 1)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color(0x66221E1F))
                    .border(GlassBorder, CircleShape)
                    .clickable(onClick = collapseWithAnimation)
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Minimize player",
                    tint = RelayColors.TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "NOW PLAYING",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        letterSpacing = 1.6.sp
                    ),
                    color = RelayColors.TextSecondary
                )
                val sub = when {
                    playerState.isBuffering -> "Buffering stream…"
                    playerState.trackCount > 1 -> "Telegram · ${playerState.trackCount} chapters"
                    else -> "Telegram stream"
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = RelayColors.Amber
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color(0x66221E1F))
                    .border(GlassBorder, CircleShape)
                    .clickable(onClick = onAddBookmarkClick)
            ) {
                Icon(
                    Icons.Filled.BookmarkAdd,
                    contentDescription = "Add bookmark",
                    tint = RelayColors.Amber,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            val isSplitWide = maxWidth >= 760.dp

            if (isSplitWide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.55f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        NowPlayingControlsColumn(
                            playerState = playerState,
                            artSize = 196.dp,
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

                    NowPlayingChaptersPanel(
                        panelTab = panelTab,
                        onSelectPanelTab = { panelTab = it },
                        activeBook = activeBook,
                        tracks = tracks,
                        currentTrackIndex = playerState.currentTrackIndex,
                        bookmarks = bookBookmarks,
                        onSelectTrack = { idx -> activeBook?.let { onPlayBook(it, idx, 0L) } },
                        onJumpToBookmark = onJumpToBookmark,
                        onDeleteBookmark = onDeleteBookmark,
                        modifier = Modifier
                            .weight(0.45f)
                            .fillMaxHeight()
                            .padding(bottom = 12.dp)
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    item(key = "controls") {
                        NowPlayingControlsColumn(
                            playerState = playerState,
                            artSize = minOf(240.dp, this@BoxWithConstraints.maxWidth - 64.dp),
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
                    item(key = "chapters_panel") {
                        NowPlayingChaptersPanel(
                            panelTab = panelTab,
                            onSelectPanelTab = { panelTab = it },
                            activeBook = activeBook,
                            tracks = tracks,
                            currentTrackIndex = playerState.currentTrackIndex,
                            bookmarks = bookBookmarks,
                            onSelectTrack = { idx -> activeBook?.let { onPlayBook(it, idx, 0L) } },
                            onJumpToBookmark = onJumpToBookmark,
                            onDeleteBookmark = onDeleteBookmark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 240.dp, max = 420.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingControlsColumn(
    playerState: PlayerState,
    artSize: Dp,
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
    val playInteraction = remember { MutableInteractionSource() }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
    ) {
        CoverImage(
            url = playerState.currentCoverUrl,
            contentDescription = playerState.currentBookTitle,
            cornerRadius = 16.dp,
            iconSize = 56.dp,
            showBorder = false,
            modifier = Modifier
                .size(artSize)
                .shadow(16.dp, RoundedCornerShape(16.dp))
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = playerState.currentBookTitle.ifBlank { "Now Playing" },
                style = MaterialTheme.typography.headlineSmall,
                color = RelayColors.TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (playerState.currentBookAuthor.isNotBlank()) {
                Text(
                    text = playerState.currentBookAuthor,
                    style = MaterialTheme.typography.bodyMedium,
                    color = RelayColors.Amber,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (playerState.trackCount > 1 && playerState.currentTrackTitle.isNotBlank()) {
                Text(
                    text = playerState.currentTrackTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = RelayColors.TextTertiary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Sleek scrubber + tabular timestamps
        Column(modifier = Modifier.fillMaxWidth()) {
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
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(RelayColors.Amber)
                    )
                },
                track = {
                    RelayProgressBar(
                        progress = sliderState.value.coerceIn(0f, 1f),
                        color = RelayColors.Amber,
                        trackColor = Color(0x33FFFFFF),
                        height = 3.dp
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
                Text(
                    if (playerState.durationMs > 0L) "-" + formatTimestamp((playerState.durationMs - shownPos).coerceAtLeast(0L)) else "--:--",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = RelayColors.TextTertiary
                )
            }
        }

        // Transport row
        val backSec = playerState.skipBackSeconds
        val fwdSec = playerState.skipForwardSeconds
        Row(
            horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPreviousTrack, modifier = Modifier.size(44.dp)) {
                Icon(
                    Icons.Filled.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = RelayColors.TextPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
            IconButton(onClick = { onSkipBy(-backSec * 1_000L) }, modifier = Modifier.size(44.dp)) {
                SkipBackGlyph(seconds = backSec, iconSize = 28.dp, tint = RelayColors.TextPrimary)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .pressFeedback(playInteraction, pressedScale = 0.93f)
                    .clip(CircleShape)
                    .background(if (playerState.isBuffering && !playerState.isPlaying) RelayColors.AmberSoft else RelayColors.Amber)
                    .clickable(interactionSource = playInteraction, indication = null, onClick = onTogglePlayPause)
            ) {
                if (playerState.isBuffering && !playerState.isPlaying) {
                    CircularProgressIndicator(
                        color = RelayColors.Amber,
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp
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
                        label = "np_play"
                    ) { playing ->
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing) "Pause" else "Play",
                            tint = RelayColors.OnAmber,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }
            IconButton(onClick = { onSkipBy(fwdSec * 1_000L) }, modifier = Modifier.size(44.dp)) {
                SkipForwardGlyph(seconds = fwdSec, iconSize = 28.dp, tint = RelayColors.TextPrimary)
            }
            IconButton(onClick = onNextTrack, modifier = Modifier.size(44.dp)) {
                Icon(
                    Icons.Filled.SkipNext,
                    contentDescription = "Next track",
                    tint = RelayColors.TextPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        // Vyse-style centered wrapped control pills (Speed, Sleep timer, Skip silence, Voice boost)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            PlayerControlMenuPill(
                icon = Icons.Filled.Speed,
                label = "${playerState.playbackSpeed}×",
                active = kotlin.math.abs(playerState.playbackSpeed - 1f) >= 0.05f,
                options = listOf(0.75f, 0.9f, 1.0f, 1.1f, 1.25f, 1.5f, 1.75f, 2.0f, 2.25f, 2.5f).map { it to "${it}×" },
                onSelect = onSetSpeed
            )
            val sleeping = playerState.sleepTimerRemainingMs > 0L || playerState.sleepAtTrackEnd
            val sleepLabel = when {
                playerState.sleepAtTrackEnd -> "Track end"
                playerState.sleepTimerRemainingMs > 0L -> formatTimestamp(playerState.sleepTimerRemainingMs)
                else -> "Sleep timer"
            }
            PlayerControlMenuPill(
                icon = Icons.Filled.Bedtime,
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
            PlayerControlTogglePill(
                icon = Icons.Filled.GraphicEq,
                label = "Skip silence",
                active = playerState.skipSilenceEnabled,
                onClick = onToggleSkipSilence
            )
            PlayerControlTogglePill(
                icon = Icons.Filled.RecordVoiceOver,
                label = "Voice boost",
                active = playerState.volumeBoostEnabled,
                onClick = onToggleVolumeBoost
            )
        }
    }
}

@Composable
private fun <T> PlayerControlMenuPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        PlayerControlTogglePill(
            icon = icon,
            label = label,
            active = active,
            onClick = { expanded = true }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = RelayColors.SurfaceCard,
            shape = RoundedCornerShape(14.dp)
        ) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text, color = RelayColors.TextPrimary) },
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
private fun PlayerControlTogglePill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val bg = if (active) RelayColors.AmberSoft else Color(0x99202028)
    val fg = if (active) RelayColors.AmberBright else RelayColors.TextSecondary
    val border = if (active) BorderStroke(1.dp, RelayColors.Amber.copy(alpha = 0.38f)) else GlassBorder
    val interaction = remember { MutableInteractionSource() }
    Surface(
        color = bg,
        contentColor = fg,
        border = border,
        shape = CircleShape,
        modifier = Modifier
            .pressFeedback(interaction, pressedScale = 0.96f)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium.tabular(), maxLines = 1)
        }
    }
}

@Composable
private fun NowPlayingChaptersPanel(
    panelTab: Int,
    onSelectPanelTab: (Int) -> Unit,
    activeBook: AudiobookEntity?,
    tracks: List<AudioTrack>,
    currentTrackIndex: Int,
    bookmarks: List<BookmarkEntity>,
    onSelectTrack: (Int) -> Unit,
    onJumpToBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color(0xD8131317),
        border = GlassBorder,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Pill toggle tabs: Chapters | Bookmarks (N)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PanelTabPill(
                    icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                    label = "Chapters",
                    selected = panelTab == 0,
                    onClick = { onSelectPanelTab(0) }
                )
                PanelTabPill(
                    icon = Icons.Filled.Bookmark,
                    label = "Bookmarks (${bookmarks.size})",
                    selected = panelTab == 1,
                    onClick = { onSelectPanelTab(1) }
                )
            }

            if (panelTab == 0) {
                if (tracks.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Single audio stream",
                            style = MaterialTheme.typography.bodySmall,
                            color = RelayColors.TextTertiary
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(tracks, key = { _, t -> "ch:${t.fileIndex}" }) { index, track ->
                            val isCurrent = index == currentTrackIndex
                            val rowBg = if (isCurrent) RelayColors.AmberSoft else Color.Transparent
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(rowBg)
                                    .clickable { onSelectTrack(index) }
                                    .padding(horizontal = 12.dp, vertical = 11.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.width(24.dp)
                                ) {
                                    if (isCurrent) {
                                        Icon(
                                            Icons.Filled.GraphicEq,
                                            contentDescription = "Playing",
                                            tint = RelayColors.Amber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "${index + 1}",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = RelayColors.TextTertiary
                                        )
                                    }
                                }
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isCurrent) RelayColors.TextPrimary else RelayColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            } else {
                if (bookmarks.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Tap the bookmark icon above to save a timestamp.",
                            style = MaterialTheme.typography.bodySmall,
                            color = RelayColors.TextTertiary,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(bookmarks, key = { "np_bm:${it.id}" }) { mark ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(RelayColors.SurfaceCard)
                                    .clickable { onJumpToBookmark(mark) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mark.label.ifBlank { "Bookmark" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = RelayColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    mark.note?.takeIf { it.isNotBlank() }?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = RelayColors.TextTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    text = formatTimestamp(mark.positionMs),
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = RelayColors.Amber
                                )
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Delete bookmark",
                                    tint = RelayColors.TextTertiary,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { onDeleteBookmark(mark.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelTabPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) RelayColors.AmberSoft else Color(0x66202028)
    val fg = if (selected) RelayColors.AmberBright else RelayColors.TextSecondary
    val border = if (selected) BorderStroke(1.dp, RelayColors.Amber.copy(alpha = 0.35f)) else GlassBorder
    Surface(
        color = bg,
        contentColor = fg,
        border = border,
        shape = CircleShape,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
            Text(label, style = MaterialTheme.typography.labelMedium.tabular(), maxLines = 1)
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
                shape = CircleShape,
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
internal fun AddBookmarkSheet(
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
