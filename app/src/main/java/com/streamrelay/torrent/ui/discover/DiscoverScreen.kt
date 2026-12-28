package com.streamrelay.torrent.ui.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.streamrelay.torrent.core.discover.DiscoverBook
import com.streamrelay.torrent.core.discover.DiscoverRepository
import com.streamrelay.torrent.core.sources.SourceResult
import com.streamrelay.torrent.core.sources.SourceSearchBundle
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.GlassBorder
import com.streamrelay.torrent.ui.theme.LocalFloatingBottomInset
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayEmptyState
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.RelaySectionHeader
import com.streamrelay.torrent.ui.theme.RelayTextField
import com.streamrelay.torrent.ui.theme.pressFeedback
import com.streamrelay.torrent.ui.theme.tabular

@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectGenre: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onBookClick: (DiscoverBook) -> Unit,
    onDismissBook: () -> Unit,
    onSaveWantToRead: (DiscoverBook) -> Unit,
    onFindMagnet: (String, String, DiscoverBook?) -> Unit,
    onDismissSources: () -> Unit,
    onSelectSourceResult: (SourceResult) -> Unit,
    onShowMessage: (String) -> Unit,
    onConsumeFeedback: () -> Unit
) {
    LaunchedEffect(state.feedbackMessage) {
        state.feedbackMessage?.let {
            onShowMessage(it)
            onConsumeFeedback()
        }
    }

    state.selectedBook?.let { book ->
        if (state.sourceBundle == null) {
            BookDetailSheet(
                book = book,
                onDismiss = onDismissBook,
                onSaveWantToRead = { onSaveWantToRead(book) },
                onFindMagnet = { onFindMagnet(book.title, book.author, book) }
            )
        }
    }

    state.sourceBundle?.let { bundle ->
        SourceResultsSheet(
            bundle = bundle,
            isSearching = state.isSearchingSources,
            resolvingUrl = state.resolvingResultUrl,
            error = state.sourceError,
            onSelect = onSelectSourceResult,
            onDismiss = onDismissSources
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Borderless search bar + refresh button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RelayTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = "Search audiobooks, authors",
                isPill = true,
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = RelayColors.TextTertiary
                    )
                },
                trailingIcon = if (state.query.isNotEmpty()) {
                    {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Clear search",
                            tint = RelayColors.TextTertiary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    onQueryChange("")
                                    onSelectGenre(DiscoverRepository.GENRE_FILTERS.first().first, "")
                                }
                                .padding(4.dp)
                        )
                    }
                } else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                containerColor = RelayColors.SurfaceCard,
                modifier = Modifier
                    .weight(1f, fill = true)
                    .widthIn(max = 680.dp)
            )
            FilledTonalIconButton(
                onClick = onRefresh,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = RelayColors.SurfaceCard,
                    contentColor = RelayColors.TextPrimary
                ),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh charts")
            }
        }

        // Borderless tonal genre pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DiscoverRepository.GENRE_FILTERS.forEach { (label, query) ->
                RelayPillChip(
                    label = label,
                    selected = state.selectedGenreLabel == label,
                    onClick = { onSelectGenre(label, query) }
                )
            }
        }

        val bottomInset = LocalFloatingBottomInset.current

        when {
            state.isLoading -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(bottom = bottomInset),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = RelayColors.Amber)
                }
            }

            state.error != null -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(start = 24.dp, end = 24.dp, bottom = bottomInset),
                    contentAlignment = Alignment.Center
                ) {
                    RelayEmptyState(
                        icon = Icons.Filled.Refresh,
                        title = "Couldn't load audiobooks",
                        subtitle = state.error,
                        tint = RelayColors.Coral,
                        action = {
                            Button(onClick = onRefresh, shape = CircleShape) {
                                Text("Retry")
                            }
                        }
                    )
                }
            }

            state.books.isEmpty() -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(start = 24.dp, end = 24.dp, bottom = bottomInset),
                    contentAlignment = Alignment.Center
                ) {
                    RelayEmptyState(
                        icon = Icons.Filled.Search,
                        title = "No audiobooks found",
                        subtitle = "Try another title, author or genre."
                    )
                }
            }

            else -> {
                val showFeatured = state.selectedGenreLabel == "Top Charts" && state.query.isBlank()
                val gridBooks = remember(state.books, showFeatured) {
                    if (showFeatured) state.books.drop(1) else state.books
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomInset),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (showFeatured) {
                        item(key = "featured", contentType = "featured", span = { GridItemSpan(maxLineSpan) }) {
                            val top = state.books.first()
                            FeaturedBookCard(
                                book = top,
                                onClick = { onBookClick(top) },
                                onSaveWantToRead = { onSaveWantToRead(top) },
                                onFindMagnet = { onFindMagnet(top.title, top.author, top) }
                            )
                        }
                    }
                    item(key = "header", contentType = "header", span = { GridItemSpan(maxLineSpan) }) {
                        RelaySectionHeader(
                            title = if (showFeatured) "Trending Audiobooks" else state.selectedGenreLabel,
                            trailing = "${state.books.size} titles"
                        )
                    }
                    items(
                        items = gridBooks,
                        key = { it.id },
                        contentType = { "book" }
                    ) { book ->
                        DiscoverBookCard(book = book, onClick = { onBookClick(book) })
                    }
                }
            }
        }
    }
}

/** Store titles carry subtitles and "(Unabridged)"; grids show the main title only. */
private fun shortTitle(title: String): String =
    title.substringBefore(": ").substringBefore(" (").trim().ifBlank { title }

@Composable
private fun FeaturedBookCard(
    book: DiscoverBook,
    onClick: () -> Unit,
    onSaveWantToRead: () -> Unit,
    onFindMagnet: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        color = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(interactionSource, pressedScale = 0.99f)
            .clip(RoundedCornerShape(20.dp))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverImage(
                url = book.coverUrl,
                contentDescription = book.title,
                cornerRadius = 12.dp,
                iconSize = 36.dp,
                showBorder = false,
                modifier = Modifier.size(120.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "#1 trending",
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = RelayColors.Amber
                    )
                    book.releaseDate?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = "· $it",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = RelayColors.TextTertiary
                        )
                    }
                }
                Text(
                    text = shortTitle(book.title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = RelayColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(book.author, book.genre)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = RelayColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                book.summary?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = RelayColors.TextTertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    FilledTonalButton(
                        onClick = onFindMagnet,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = RelayColors.Amber,
                            contentColor = RelayColors.OnAmber
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Find Magnet", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = onSaveWantToRead,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = RelayColors.SurfaceHigh,
                            contentColor = RelayColors.TextPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverBookCard(
    book: DiscoverBook,
    onClick: () -> Unit
) {
    val displayTitle = remember(book.title) { shortTitle(book.title) }
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(interactionSource, pressedScale = 0.96f)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CoverImage(
            url = book.coverUrl,
            contentDescription = book.title,
            cornerRadius = 12.dp,
            iconSize = 36.dp,
            decodeSizePx = 360,
            showBorder = false,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        )
        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = RelayColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (book.author.isNotBlank()) {
                Text(
                    text = book.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = RelayColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookDetailSheet(
    book: DiscoverBook,
    onDismiss: () -> Unit,
    onSaveWantToRead: () -> Unit,
    onFindMagnet: () -> Unit
) {
    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top
            ) {
                CoverImage(
                    url = book.coverUrl,
                    contentDescription = book.title,
                    cornerRadius = 18.dp,
                    iconSize = 36.dp,
                    modifier = Modifier.size(116.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = RelayColors.TextPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (book.author.isNotBlank()) {
                        Text(
                            text = book.author,
                            style = MaterialTheme.typography.titleSmall,
                            color = RelayColors.Amber
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        book.genre?.takeIf { it.isNotBlank() }?.let {
                            RelayBadgePill(it)
                        }
                        book.releaseDate?.takeIf { it.isNotBlank() }?.let {
                            RelayBadgePill(it)
                        }
                    }
                }
            }

            if (!book.summary.isNullOrBlank()) {
                Surface(
                    color = RelayColors.SurfaceCard,
                    border = GlassBorder,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = book.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = RelayColors.TextSecondary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onSaveWantToRead,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.SurfaceHigh,
                        contentColor = RelayColors.TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Want to Read", maxLines = 1)
                }
                Button(
                    onClick = onFindMagnet,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RelayColors.Amber,
                        contentColor = RelayColors.OnAmber
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Find Magnet", maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceResultsSheet(
    bundle: SourceSearchBundle,
    isSearching: Boolean,
    resolvingUrl: String?,
    error: String?,
    onSelect: (SourceResult) -> Unit,
    onDismiss: () -> Unit
) {
    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .heightIn(min = 180.dp, max = 540.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Find Magnet",
                    style = MaterialTheme.typography.titleLarge,
                    color = RelayColors.TextPrimary
                )
                Text(
                    text = bundle.query,
                    style = MaterialTheme.typography.bodySmall,
                    color = RelayColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (bundle.outcomes.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    bundle.outcomes.forEach { outcome ->
                        val isErr = outcome.error != null
                        RelayBadgePill(
                            text = if (isErr) {
                                "${outcome.sourceName}: ${outcome.error.take(30)}"
                            } else {
                                "${outcome.sourceName}: ${outcome.results.size} found"
                            },
                            containerColor = if (isErr) RelayColors.CoralSoft else RelayColors.EmeraldSoft,
                            contentColor = if (isErr) RelayColors.Coral else RelayColors.Emerald
                        )
                    }
                }
            }

            error?.let {
                Surface(
                    color = RelayColors.CoralSoft,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = it,
                        color = RelayColors.Coral,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            when {
                isSearching -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = RelayColors.Amber)
                            Text(
                                text = "Searching AudioBookBay & Extto…",
                                style = MaterialTheme.typography.bodySmall,
                                color = RelayColors.TextSecondary
                            )
                        }
                    }
                }

                bundle.results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No matching audiobook torrents found.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = RelayColors.TextSecondary
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(bundle.results, key = { "${it.sourceId}:${it.detailUrl}" }) { result ->
                            val isResolving = resolvingUrl == result.detailUrl
                            Surface(
                                color = RelayColors.SurfaceCard,
                                border = GlassBorder,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = result.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = RelayColors.TextPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            RelayBadgePill(
                                                text = result.sourceName,
                                                containerColor = RelayColors.AmberSoft,
                                                contentColor = RelayColors.Amber
                                            )
                                            result.sizeText?.let { RelayBadgePill(it) }
                                            result.formatText?.let { RelayBadgePill(it) }
                                            result.seeders?.let {
                                                RelayBadgePill(
                                                    text = "$it seeders",
                                                    containerColor = RelayColors.EmeraldSoft,
                                                    contentColor = RelayColors.Emerald
                                                )
                                            }
                                        }
                                    }
                                    if (isResolving) {
                                        CircularProgressIndicator(
                                            color = RelayColors.Amber,
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        FilledTonalButton(
                                            enabled = resolvingUrl == null,
                                            shape = CircleShape,
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = RelayColors.Amber,
                                                contentColor = RelayColors.OnAmber
                                            ),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                            onClick = { onSelect(result) }
                                        ) {
                                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Get", maxLines = 1)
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
