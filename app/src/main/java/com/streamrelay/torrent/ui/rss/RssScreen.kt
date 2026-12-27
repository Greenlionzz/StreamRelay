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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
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
import com.streamrelay.torrent.data.local.RssItemEntity
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.RelayTextField
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.streamrelay.torrent.ui.theme.GlassBorder
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayEmptyState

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
    onShowMessage: (String) -> Unit,
    onConsumeMessage: () -> Unit
) {
    var showAddSheet by remember { mutableStateOf(false) }
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }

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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "RSS Feeds",
                    style = MaterialTheme.typography.titleLarge,
                    color = RelayColors.TextPrimary
                )
                Text(
                    text = "${state.feeds.size} subscribed · ${state.items.size} items",
                    style = MaterialTheme.typography.labelSmall,
                    color = RelayColors.TextTertiary
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.isRefreshing) {
                    CircularProgressIndicator(
                        color = RelayColors.Amber,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    FilledTonalIconButton(
                        onClick = onRefreshAll,
                        enabled = state.feeds.isNotEmpty(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = RelayColors.SurfaceCard,
                            contentColor = RelayColors.TextPrimary
                        )
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh feeds")
                    }
                }
                FilledTonalButton(
                    onClick = { showAddSheet = true },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.Amber,
                        contentColor = RelayColors.OnAmber
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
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
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Remove feed",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .clickable { onDeleteFeed(feed.id) }
                            )
                        }
                    )
                }
            }
        }

        if (state.items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                RelayEmptyState(
                    icon = Icons.Filled.RssFeed,
                    title = if (state.feeds.isEmpty()) "No RSS feeds added" else "No feed items yet",
                    subtitle = "Add an audiobook RSS or Atom feed to see posters, metadata, and quick transfers."
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 360.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.items, key = { it.id }, contentType = { "rss_item" }) { item ->
                    RssItemCard(
                        item = item,
                        dateLabel = dateFormat.format(Date(item.publishedAt)),
                        isResolving = state.resolvingItemId == item.id,
                        onTransfer = { onTransferItem(item) },
                        onSearchSources = { onSearchSources(item) },
                        onSaveWantToRead = { onSaveWantToRead(item) }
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
                                shape = CircleShape,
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
                                    Text("Loading more…")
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
    isResolving: Boolean,
    onTransfer: () -> Unit,
    onSearchSources: () -> Unit,
    onSaveWantToRead: () -> Unit
) {
    Surface(
        color = RelayColors.SurfaceCard,
        border = GlassBorder,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                CoverImage(
                    url = item.coverUrl,
                    contentDescription = item.title,
                    cornerRadius = 12.dp,
                    iconSize = 26.dp,
                    modifier = Modifier.size(width = 92.dp, height = 132.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = RelayColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sub = listOfNotNull(item.author?.takeIf { it.isNotBlank() }, dateLabel)
                        .joinToString(" · ")
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = RelayColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!item.magnetUri.isNullOrBlank()) {
                            RelayBadgePill(
                                text = "Magnet",
                                containerColor = RelayColors.EmeraldSoft,
                                contentColor = RelayColors.Emerald
                            )
                        } else if (item.isAbbDetailLink) {
                            RelayBadgePill(
                                text = "ABB",
                                containerColor = RelayColors.AmberSoft,
                                contentColor = RelayColors.Amber
                            )
                        }
                        item.formatTag?.let { RelayBadgePill(it) }
                        item.bitrateTag?.let { RelayBadgePill(it) }
                    }
                    item.summary?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = RelayColors.TextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onSaveWantToRead,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.SurfaceHigh,
                        contentColor = RelayColors.TextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Want", style = MaterialTheme.typography.labelMedium)
                }

                if (item.canTransferDirectly) {
                    FilledTonalButton(
                        onClick = onSearchSources,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = RelayColors.SurfaceHigh,
                            contentColor = RelayColors.TextSecondary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Find", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        enabled = !isResolving,
                        onClick = onTransfer,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RelayColors.Amber,
                            contentColor = RelayColors.OnAmber
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        if (isResolving) {
                            CircularProgressIndicator(
                                color = RelayColors.OnAmber,
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("Transfer", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    Button(
                        onClick = onSearchSources,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RelayColors.Amber,
                            contentColor = RelayColors.OnAmber
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Find Magnet", style = MaterialTheme.typography.labelMedium)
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
