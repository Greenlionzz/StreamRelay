package com.streamrelay.torrent.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.streamrelay.torrent.core.player.AudioTrackCodec
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.BookmarkEntity
import com.streamrelay.torrent.ui.ByteFormat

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
    onMoveShelf: (String, String) -> Unit,
    onDeleteBook: (String) -> Unit,
    onAddBookmark: (String, String) -> Unit,
    onJumpToBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onFindMagnet: (AudiobookEntity) -> Unit,
    onSyncChannel: () -> Unit,
    onShowMessage: (String) -> Unit,
    onConsumeMessage: () -> Unit
) {
    var showBookmarkDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.statusMessage, state.playerState.errorMessage) {
        val msg = state.statusMessage ?: state.playerState.errorMessage
        if (msg != null) {
            onShowMessage(msg)
            onConsumeMessage()
        }
    }

    if (showBookmarkDialog) {
        AddBookmarkDialog(
            timestampMs = state.playerState.positionMs,
            onDismiss = { showBookmarkDialog = false },
            onSave = { label, note ->
                showBookmarkDialog = false
                onAddBookmark(label, note)
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = selectedTab.ordinal,
            edgePadding = 8.dp
        ) {
            LibraryShelfTab.entries.forEach { tab ->
                val count = when (tab) {
                    LibraryShelfTab.NOW_PLAYING -> state.nowPlayingBooks.size
                    LibraryShelfTab.WANT_TO_READ -> state.wantToReadBooks.size
                    LibraryShelfTab.CHANNEL -> state.channelBooks.size
                    LibraryShelfTab.FINISHED -> state.finishedBooks.size
                    LibraryShelfTab.BOOKMARKS -> state.bookmarks.size
                }
                Tab(
                    selected = selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    text = {
                        Text(if (count > 0) "${tab.label} ($count)" else tab.label)
                    }
                )
            }
        }

        when (selectedTab) {
            LibraryShelfTab.NOW_PLAYING -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.playerState.hasActiveItem) {
                        item(key = "active_player") {
                            FullPlayerCard(
                                playerState = state.playerState,
                                onTogglePlayPause = onTogglePlayPause,
                                onSeekTo = onSeekTo,
                                onSkipBy = onSkipBy,
                                onNextTrack = onNextTrack,
                                onPreviousTrack = onPreviousTrack,
                                onSetSpeed = onSetSpeed,
                                onSetSleepTimer = onSetSleepTimer,
                                onAddBookmarkClick = { showBookmarkDialog = true }
                            )
                        }
                    }

                    val activeBook = state.playerState.currentBookId?.let { state.booksById[it] }
                    if (activeBook != null) {
                        val tracks = AudioTrackCodec.decode(activeBook.tracksJson)
                        if (tracks.size > 1) {
                            item(key = "chapters_header") {
                                Text(
                                    text = "Chapters (${tracks.size})",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            items(tracks, key = { "${activeBook.id}:ch:${it.fileIndex}" }) { track ->
                                val idx = tracks.indexOf(track)
                                val isCurrent = idx == state.playerState.currentTrackIndex
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onPlayBook(activeBook, idx, 0L) },
                                    colors = if (isCurrent) {
                                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                                    } else {
                                        CardDefaults.cardColors()
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = ByteFormat.bytes(track.totalSizeBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.nowPlayingBooks.isEmpty() && !state.playerState.hasActiveItem) {
                        item {
                            EmptyShelfNotice(
                                title = "Nothing playing yet",
                                subtitle = "Sync your Telegram channel or play a book from your library.",
                                actionLabel = "Sync Channel",
                                onAction = onSyncChannel
                            )
                        }
                    } else {
                        items(state.nowPlayingBooks, key = { it.id }) { book ->
                            LibraryBookCard(
                                book = book,
                                onPlay = { onPlayBook(book, null, null) },
                                onFindMagnet = { onFindMagnet(book) },
                                onMarkFinished = { onMoveShelf(book.id, AudiobookEntity.SHELF_FINISHED) },
                                onDelete = { onDeleteBook(book.id) }
                            )
                        }
                    }
                }
            }

            LibraryShelfTab.WANT_TO_READ -> {
                BookShelfList(
                    books = state.wantToReadBooks,
                    emptyTitle = "Want to Read is empty",
                    emptySubtitle = "Save audiobooks from Discover or RSS feeds to track them here.",
                    onPlay = { onPlayBook(it, null, null) },
                    onFindMagnet = onFindMagnet,
                    onMarkFinished = { onMoveShelf(it.id, AudiobookEntity.SHELF_FINISHED) },
                    onDelete = { onDeleteBook(it.id) }
                )
            }

            LibraryShelfTab.CHANNEL -> {
                BookShelfList(
                    books = state.channelBooks,
                    emptyTitle = "No uncategorized channel books",
                    emptySubtitle = "Tap Sync Channel to scan your private Telegram channel for uploaded audiobooks.",
                    emptyActionLabel = "Sync Channel",
                    onEmptyAction = onSyncChannel,
                    onPlay = { onPlayBook(it, null, null) },
                    onFindMagnet = onFindMagnet,
                    onMarkFinished = { onMoveShelf(it.id, AudiobookEntity.SHELF_FINISHED) },
                    onDelete = { onDeleteBook(it.id) }
                )
            }

            LibraryShelfTab.FINISHED -> {
                BookShelfList(
                    books = state.finishedBooks,
                    emptyTitle = "No finished audiobooks",
                    emptySubtitle = "Books completed or marked finished appear here.",
                    onPlay = { onPlayBook(it, 0, 0L) },
                    onFindMagnet = onFindMagnet,
                    onMarkFinished = null,
                    onDelete = { onDeleteBook(it.id) }
                )
            }

            LibraryShelfTab.BOOKMARKS -> {
                if (state.bookmarks.isEmpty()) {
                    EmptyShelfNotice(
                        title = "No bookmarks yet",
                        subtitle = "While listening, tap the bookmark button to save a timestamped note."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.bookmarks, key = { it.id }) { mark ->
                            val book = state.booksById[mark.audiobookId]
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToBookmark(mark) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = book?.title ?: "Audiobook",
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Track ${mark.trackIndex + 1} · ${formatTimestamp(mark.positionMs)} — ${mark.label}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        mark.note?.let {
                                            Text(
                                                text = it,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onDeleteBookmark(mark.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete bookmark")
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

@Composable
private fun FullPlayerCard(
    playerState: PlayerState,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBy: (Long) -> Unit,
    onNextTrack: () -> Unit,
    onPreviousTrack: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onAddBookmarkClick: () -> Unit
) {
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    val duration = playerState.durationMs.coerceAtLeast(1L)
    val shownPos = if (dragging) dragPos.toLong() else playerState.positionMs.coerceIn(0L, duration)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(8.dp))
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
                        Icon(Icons.Filled.Headphones, contentDescription = null)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playerState.currentBookTitle.ifBlank { "Now Playing" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (playerState.currentBookAuthor.isNotBlank()) {
                        Text(
                            text = playerState.currentBookAuthor,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    if (playerState.currentTrackTitle.isNotBlank()) {
                        Text(
                            text = "Track ${playerState.currentTrackIndex + 1}/${playerState.trackCount.coerceAtLeast(1)} · ${playerState.currentTrackTitle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onAddBookmarkClick) {
                    Icon(Icons.Filled.BookmarkAdd, contentDescription = "Add bookmark")
                }
            }

            Column {
                Slider(
                    value = shownPos.toFloat(),
                    onValueChange = {
                        dragging = true
                        dragPos = it
                    },
                    onValueChangeFinished = {
                        onSeekTo(dragPos.toLong())
                        dragging = false
                    },
                    valueRange = 0f..duration.toFloat(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatTimestamp(shownPos), style = MaterialTheme.typography.labelSmall)
                    if (playerState.isBuffering) {
                        Text(
                            "Buffering…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(formatTimestamp(playerState.durationMs), style = MaterialTheme.typography.labelSmall)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPreviousTrack) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous track")
                }
                IconButton(onClick = { onSkipBy(-15_000L) }) {
                    Icon(Icons.Filled.Replay10, contentDescription = "Back 15s")
                }
                FilledTonalIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(52.dp)
                ) {
                    if (playerState.isBuffering && !playerState.isPlaying) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            if (playerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "Pause" else "Play"
                        )
                    }
                }
                IconButton(onClick = { onSkipBy(30_000L) }) {
                    Icon(Icons.Filled.Forward30, contentDescription = "Forward 30s")
                }
                IconButton(onClick = onNextTrack) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next track")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Speed", style = MaterialTheme.typography.labelSmall)
                listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f).forEach { spd ->
                    FilterChip(
                        selected = kotlin.math.abs(playerState.playbackSpeed - spd) < 0.05f,
                        onClick = { onSetSpeed(spd) },
                        label = { Text("${spd}×") }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val sleepLabel = if (playerState.sleepTimerRemainingMs > 0L) {
                    "Sleep (${formatTimestamp(playerState.sleepTimerRemainingMs)})"
                } else {
                    "Sleep"
                }
                Text(sleepLabel, style = MaterialTheme.typography.labelSmall)
                listOf(0 to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m").forEach { (min, label) ->
                    val isSelected = (min == 0 && playerState.sleepTimerRemainingMs == 0L)
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSetSleepTimer(min) },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BookShelfList(
    books: List<AudiobookEntity>,
    emptyTitle: String,
    emptySubtitle: String,
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    onPlay: (AudiobookEntity) -> Unit,
    onFindMagnet: (AudiobookEntity) -> Unit,
    onMarkFinished: ((AudiobookEntity) -> Unit)?,
    onDelete: (AudiobookEntity) -> Unit
) {
    if (books.isEmpty()) {
        EmptyShelfNotice(emptyTitle, emptySubtitle, emptyActionLabel, onEmptyAction)
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(books, key = { it.id }) { book ->
                LibraryBookCard(
                    book = book,
                    onPlay = { onPlay(book) },
                    onFindMagnet = { onFindMagnet(book) },
                    onMarkFinished = onMarkFinished?.let { cb -> { cb(book) } },
                    onDelete = { onDelete(book) }
                )
            }
        }
    }
}

@Composable
private fun LibraryBookCard(
    book: AudiobookEntity,
    onPlay: () -> Unit,
    onFindMagnet: () -> Unit,
    onMarkFinished: (() -> Unit)?,
    onDelete: () -> Unit
) {
    val progress = if (book.durationMs > 0L) {
        (book.positionMs.toFloat() / book.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (!book.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = book.coverUrl,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Filled.Headphones, contentDescription = null)
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                val info = buildList {
                    if (book.totalSizeBytes > 0L) add(ByteFormat.bytes(book.totalSizeBytes))
                    if (book.positionMs > 0L) add("at ${formatTimestamp(book.positionMs)}")
                    if (!book.hasPlayableAudio) add("Not in Telegram yet")
                }.joinToString(" · ")
                if (info.isNotBlank()) {
                    Text(
                        text = info,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (progress > 0f) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            }

            if (book.hasPlayableAudio) {
                IconButton(onClick = onPlay) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play")
                }
            } else {
                IconButton(onClick = onFindMagnet) {
                    Icon(Icons.Filled.Search, contentDescription = "Find magnet")
                }
            }
            if (onMarkFinished != null) {
                IconButton(onClick = onMarkFinished) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Mark finished")
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove")
            }
        }
    }
}

@Composable
private fun EmptyShelfNotice(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@Composable
private fun AddBookmarkDialog(
    timestampMs: Long,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bookmark at ${formatTimestamp(timestampMs)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(label, note) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
