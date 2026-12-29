package com.streamrelay.torrent.ui.rss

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.streamrelay.torrent.core.player.ChapterCodec
import com.streamrelay.torrent.data.local.RssFeedEntity
import com.streamrelay.torrent.data.local.RssItemEntity
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.LocalFloatingBottomInset
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayEmptyState
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.RelayProgressBar
import com.streamrelay.torrent.ui.theme.RelayTextField
import com.streamrelay.torrent.ui.theme.tabular
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class RssFilter(val label: String) {
    ALL("All"),
    TORRENTS("Torrents"),
    PODCASTS("Podcasts")
}

private enum class RssSort(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    UNFINISHED("Unfinished")
}

@Composable
fun RssScreen(
    state: RssUiState,
    onAddFeed: (String) -> Unit,
    onDeleteFeed: (String) -> Unit,
    onRefreshAll: () -> Unit,
    onLoadMore: () -> Unit,
    onTransferItem: (RssItemEntity) -> Unit,
    onSearchSources: (RssItemEntity) -> Unit,
    onSaveWantToRead: (RssItemEntity) -> Unit,
    onPlayPodcastEpisode: (RssItemEntity) -> Unit = {},
    onMarkEpisodePlayed: (String, Boolean) -> Unit = { _, _ -> },
    onShowMessage: (String) -> Unit,
    onConsumeMessage: () -> Unit
) {
    var showAddSheet by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(RssFilter.ALL) }
    var sort by remember { mutableStateOf(RssSort.NEWEST) }
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    val bottomInset = LocalFloatingBottomInset.current
    val showSourceBadge = state.feeds.size > 1
    val feedTypes = remember(state.feeds) { state.feeds.associate { it.id to it.feedType } }
    val visibleItems = remember(state.items, feedTypes, filter, sort) {
        val filtered = state.items.filter { item ->
            val isPod = item.isStreamableEpisode || feedTypes[item.feedId] == RssFeedEntity.FEED_TYPE_PODCAST
            when (filter) {
                RssFilter.ALL -> true
                RssFilter.TORRENTS -> !isPod
                RssFilter.PODCASTS -> isPod
            }
        }
        when (sort) {
            RssSort.NEWEST -> filtered.sortedByDescending { it.publishedAt }
            RssSort.OLDEST -> filtered.sortedBy { it.publishedAt }
            RssSort.UNFINISHED -> filtered.filter { !it.isPodcastPlayed }.sortedByDescending { it.publishedAt }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            onShowMessage(it)
            onConsumeMessage()
        }
    }

    if (showAddSheet) {
        AddFeedSheet(
            onDismiss = { showAddSheet = false },
            onConfirm = { url ->
                showAddSheet = false
                onAddFeed(url)
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Single compact toolbar row — avoids duplicating the TopAppBar "RSS" title.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${state.feeds.size} subscribed · ${state.items.size} items",
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = RelayColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.isRefreshing) {
                    Box(
                        modifier = Modifier.size(40.dp),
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
                        onClick = onRefreshAll,
                        enabled = state.feeds.isNotEmpty(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = RelayColors.SurfaceCard,
                            contentColor = RelayColors.TextPrimary
                        ),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh feeds", modifier = Modifier.size(20.dp))
                    }
                }
                FilledTonalButton(
                    onClick = { showAddSheet = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.Amber,
                        contentColor = RelayColors.OnAmber
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.height(40.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Feed")
                }
            }
        }

        if (state.feeds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.feeds.forEach { feed ->
                    val hasErr = feed.lastError != null
                    RelayPillChip(
                        label = feed.title,
                        selected = hasErr,
                        selectedContainer = RelayColors.CoralSoft,
                        selectedContent = RelayColors.Coral,
                        unselectedContainer = RelayColors.SurfaceCard,
                        unselectedContent = RelayColors.TextPrimary,
                        onClick = {
                            feed.lastError?.let { onShowMessage("${feed.title}: $it") }
                        },
                        trailingContent = {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { onDeleteFeed(feed.id) }
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Remove feed",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    )
                }
            }
        }

        if (state.feeds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RssFilter.entries.forEach { f ->
                    RelayPillChip(
                        label = f.label,
                        selected = filter == f,
                        onClick = { filter = f },
                        unselectedContainer = RelayColors.SurfaceCard
                    )
                }
                RssSort.entries.forEach { s ->
                    RelayPillChip(
                        label = s.label,
                        selected = sort == s,
                        onClick = { sort = s },
                        unselectedContainer = RelayColors.SurfaceHigh
                    )
                }
            }
        }

        if (visibleItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 24.dp, end = 24.dp, bottom = bottomInset),
                contentAlignment = Alignment.Center
            ) {
                RelayEmptyState(
                    icon = Icons.Filled.RssFeed,
                    title = if (state.feeds.isEmpty()) "No RSS feeds added" else "No matching items",
                    subtitle = "Add an audiobook or podcast RSS/Atom feed to stream episodes or transfer books."
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 328.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomInset),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(visibleItems, key = { it.id }, contentType = { "rss_item" }) { item ->
                    RssItemCard(
                        item = item,
                        dateLabel = dateFormat.format(Date(item.publishedAt)),
                        showSourceBadge = showSourceBadge,
                        isResolving = state.resolvingItemId == item.id,
                        onTransfer = { onTransferItem(item) },
                        onSearchSources = { onSearchSources(item) },
                        onSaveWantToRead = { onSaveWantToRead(item) },
                        onPlayEpisode = { onPlayPodcastEpisode(item) },
                        onTogglePlayed = { onMarkEpisodePlayed(item.id, !item.isPodcastPlayed) }
                    )
                }
                if (state.canLoadMore) {
                    item(key = "load_more", contentType = "load_more", span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            FilledTonalButton(
                                enabled = !state.isLoadingMore && !state.isRefreshing,
                                onClick = onLoadMore,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = RelayColors.SurfaceHigh,
                                    contentColor = RelayColors.TextPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                            ) {
                                if (state.isLoadingMore) {
                                    CircularProgressIndicator(
                                        color = RelayColors.Amber,
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Loading more")
                                } else {
                                    Text("Load More")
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
private fun RssItemCard(
    item: RssItemEntity,
    dateLabel: String,
    showSourceBadge: Boolean,
    isResolving: Boolean,
    onTransfer: () -> Unit,
    onSearchSources: () -> Unit,
    onSaveWantToRead: () -> Unit,
    onPlayEpisode: () -> Unit = {},
    onTogglePlayed: () -> Unit = {}
) {
    Surface(
        color = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                CoverImage(
                    url = item.coverUrl,
                    contentDescription = item.title,
                    cornerRadius = 10.dp,
                    iconSize = 24.dp,
                    showBorder = false,
                    modifier = Modifier.size(width = 80.dp, height = 112.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = RelayColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOfNotNull(
                        item.author?.takeIf { it.isNotBlank() },
                        dateLabel,
                        item.durationMs.takeIf { it > 0L }?.let { ChapterCodec.formatMs(it) }
                    ).joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = RelayColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val hasPills = !item.magnetUri.isNullOrBlank() ||
                        item.isStreamableEpisode ||
                        (showSourceBadge && item.isAbbDetailLink) ||
                        item.formatTag != null ||
                        item.bitrateTag != null
                    if (hasPills) {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (item.isStreamableEpisode) {
                                RelayBadgePill(
                                    text = if (item.isPodcastPlayed) "Played" else "Podcast",
                                    containerColor = if (item.isPodcastPlayed) RelayColors.EmeraldSoft else RelayColors.CyanSoft,
                                    contentColor = if (item.isPodcastPlayed) RelayColors.Emerald else RelayColors.Cyan
                                )
                            } else if (!item.magnetUri.isNullOrBlank()) {
                                RelayBadgePill(
                                    text = "Magnet",
                                    containerColor = RelayColors.EmeraldSoft,
                                    contentColor = RelayColors.Emerald
                                )
                            } else if (showSourceBadge && item.isAbbDetailLink) {
                                RelayBadgePill(
                                    text = "ABB",
                                    containerColor = RelayColors.AmberSoft,
                                    contentColor = RelayColors.Amber
                                )
                            }
                            item.formatTag?.let { RelayBadgePill(it) }
                            item.bitrateTag?.let { RelayBadgePill(it) }
                        }
                    }
                    if (item.isStreamableEpisode && item.positionMs > 0L && item.durationMs > 0L) {
                        RelayProgressBar(
                            progress = (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f),
                            color = RelayColors.Amber,
                            height = 4.dp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    item.summary?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = RelayColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }

            // Roomy, mobile-safe action bar — max 1 primary + 1 secondary text button + icon search.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = if (item.isStreamableEpisode) onTogglePlayed else onSaveWantToRead,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (item.isStreamableEpisode && item.isPodcastPlayed) RelayColors.EmeraldSoft else RelayColors.SurfaceHigh,
                        contentColor = if (item.isStreamableEpisode && item.isPodcastPlayed) RelayColors.Emerald else RelayColors.TextSecondary
                    ),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        if (item.isStreamableEpisode) Icons.Filled.Check else Icons.Filled.BookmarkAdd,
                        contentDescription = if (item.isStreamableEpisode) "Mark played" else "Save to Want to Read",
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (item.isStreamableEpisode) {
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onPlayEpisode,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RelayColors.Amber,
                            contentColor = RelayColors.OnAmber
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.height(40.dp)
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (item.positionMs > 0L && !item.isPodcastPlayed) "Resume" else "Stream",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                } else if (item.canTransferDirectly) {
                    IconButton(
                        onClick = onSearchSources,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = "Find alternate sources",
                            tint = RelayColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        enabled = !isResolving,
                        onClick = onTransfer,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RelayColors.Amber,
                            contentColor = RelayColors.OnAmber
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.height(40.dp)
                    ) {
                        if (isResolving) {
                            CircularProgressIndicator(
                                color = RelayColors.OnAmber,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Transfer", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onSearchSources,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RelayColors.Amber,
                            contentColor = RelayColors.OnAmber
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.height(40.dp)
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Find Magnet", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddFeedSheet(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var url by remember { mutableStateOf("") }

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Add RSS / Atom Feed",
                style = MaterialTheme.typography.titleLarge,
                color = RelayColors.TextPrimary
            )
            Text(
                text = "Supports AudioBookBay RSS (e.g. https://audiobookbay.lu/?feed=rss2&s=), Atom feeds, and podcast feeds.",
                style = MaterialTheme.typography.bodySmall,
                color = RelayColors.TextSecondary
            )
            RelayTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = "https://example.com/feed.xml",
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = url.trim().startsWith("http"),
                onClick = { onConfirm(url.trim()) },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RelayColors.Amber,
                    contentColor = RelayColors.OnAmber
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Subscribe")
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
