package com.streamrelay.torrent.ui.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Precision
import com.streamrelay.torrent.core.discover.DiscoverBook
import com.streamrelay.torrent.core.discover.DiscoverRepository
import com.streamrelay.torrent.core.sources.SourceResult
import com.streamrelay.torrent.core.sources.SourceSearchBundle
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.ui.library.formatTimestamp
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.GlassBorder
import com.streamrelay.torrent.ui.theme.LocalFloatingBottomInset
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayEmptyState
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.RelayProgressBar
import com.streamrelay.torrent.ui.theme.RelayTextField
import com.streamrelay.torrent.ui.theme.pressFeedback
import com.streamrelay.torrent.ui.theme.tabular

@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    continueListeningBooks: List<AudiobookEntity> = emptyList(),
    showInlineSearch: Boolean = false,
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
    onPlayBook: (AudiobookEntity) -> Unit = {},
    onDismissContinue: (AudiobookEntity) -> Unit = {},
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

    val bottomInset = LocalFloatingBottomInset.current
    val showFeatured = state.selectedGenreLabel == "Top Charts" && state.query.isBlank() && state.books.isNotEmpty()
    val gridBooks = remember(state.books, showFeatured) { state.books }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 148.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomInset),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Serif header row ("Discover" + "Fresh picks & latest releases" | Refresh pill)
        item(key = "discover_header", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Discover",
                        style = MaterialTheme.typography.headlineSmall,
                        color = RelayColors.TextPrimary
                    )
                    Text(
                        text = "Fresh picks & latest releases",
                        style = MaterialTheme.typography.bodySmall,
                        color = RelayColors.TextTertiary
                    )
                }
                Surface(
                    color = RelayColors.SurfaceCard,
                    border = GlassBorder,
                    shape = CircleShape,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onRefresh)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "Refresh",
                            tint = RelayColors.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Refresh",
                            style = MaterialTheme.typography.labelMedium,
                            color = RelayColors.TextPrimary
                        )
                    }
                }
            }
        }

        // Mobile inline search bar (tablet uses global top search bar)
        if (showInlineSearch) {
            item(key = "inline_search", span = { GridItemSpan(maxLineSpan) }) {
                RelayTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    placeholder = "Titles and authors",
                    isPill = true,
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = RelayColors.TextTertiary)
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
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Featured Today atmospheric hero banner
        if (showFeatured && !state.isLoading && state.error == null) {
            item(key = "featured", span = { GridItemSpan(maxLineSpan) }) {
                FeaturedTodayBanner(
                    book = state.books.first(),
                    onFindMagnet = {
                        val b = state.books.first()
                        onFindMagnet(b.title, b.author, b)
                    },
                    onDetails = { onBookClick(state.books.first()) }
                )
            }
        }

        // Continue listening horizontal row (matching Vyse screenshot 2)
        if (continueListeningBooks.isNotEmpty()) {
            item(key = "continue_header", span = { GridItemSpan(maxLineSpan) }) {
                SerifSectionTitle(title = "Continue listening")
            }
            item(key = "continue_row", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(continueListeningBooks, key = { "cont:${it.id}" }) { book ->
                        ContinueListeningCard(
                            book = book,
                            onPlay = { onPlayBook(book) },
                            onDismiss = { onDismissContinue(book) }
                        )
                    }
                }
            }
        }

        // Trending & Bestsellers header + LIVE CHARTS pill
        item(key = "trending_header", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                    SerifSectionTitle(
                        title = if (state.query.isBlank() || state.selectedGenreLabel != "Top Charts") {
                            "Trending & Bestsellers"
                        } else {
                            "Search Results"
                        }
                    )
                    Text(
                        text = "Live charts · Tap any book to search your sources",
                        style = MaterialTheme.typography.bodySmall,
                        color = RelayColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 13.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = RelayColors.AmberSoft,
                    border = BorderStroke(1.dp, RelayColors.Amber.copy(alpha = 0.3f)),
                    shape = CircleShape
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = null,
                            tint = RelayColors.Amber,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "LIVE CHARTS",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.6.sp
                            ),
                            color = RelayColors.Amber
                        )
                    }
                }
            }
        }

        // Genre filter pills
        item(key = "genre_pills", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DiscoverRepository.GENRE_FILTERS.forEach { (label, query) ->
                    val displayLabel = if (label == "Top Charts") "All Genres" else label
                    RelayPillChip(
                        label = displayLabel,
                        selected = state.selectedGenreLabel == label,
                        onClick = { onSelectGenre(label, query) }
                    )
                }
            }
        }

        when {
            state.isLoading -> {
                item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = RelayColors.Amber)
                    }
                }
            }

            state.error != null -> {
                item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        RelayEmptyState(
                            icon = Icons.Filled.Refresh,
                            title = "Couldn't load audiobooks",
                            subtitle = state.error,
                            tint = RelayColors.Coral,
                            action = {
                                Button(
                                    onClick = onRefresh,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = RelayColors.Amber,
                                        contentColor = RelayColors.OnAmber
                                    )
                                ) {
                                    Text("Retry")
                                }
                            }
                        )
                    }
                }
            }

            state.books.isEmpty() -> {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        RelayEmptyState(
                            icon = Icons.Filled.Search,
                            title = "No audiobooks found",
                            subtitle = "Try another title, author or genre."
                        )
                    }
                }
            }

            else -> {
                itemsIndexed(
                    items = gridBooks,
                    key = { _, book -> book.id },
                    contentType = { _, _ -> "book" }
                ) { index, book ->
                    RankedDiscoverBookCard(
                        rank = index + 1,
                        book = book,
                        onClick = { onBookClick(book) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SerifSectionTitle(title: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(width = 3.dp, height = 18.dp)
                .clip(CircleShape)
                .background(RelayColors.Amber)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = RelayColors.TextPrimary
        )
    }
}

/** Store titles carry subtitles and "(Unabridged)"; grids show the main title only. */
private fun shortTitle(title: String): String =
    title.substringBefore(": ").substringBefore(" (").trim().ifBlank { title }

@Composable
private fun FeaturedTodayBanner(
    book: DiscoverBook,
    onFindMagnet: () -> Unit,
    onDetails: () -> Unit
) {
    val context = LocalPlatformContext.current
    val bgRequest = remember(book.coverUrl, context) {
        book.coverUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(24)
                .precision(Precision.EXACT)
                .build()
        }
    }
    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RelayColors.SurfaceCard)
            .border(GlassBorder, shape)
            .clickable(onClick = onDetails)
    ) {
        // Cover-matched atmospheric gradient strictly inside the Featured banner
        if (bgRequest != null) {
            AsyncImage(
                model = bgRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.52f,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xF0111216),
                                0.45f to Color(0xCC16161B),
                                1.0f to Color(0x66120E0D)
                            )
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = RelayColors.Amber,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "FEATURED TODAY",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            letterSpacing = 0.8.sp
                        ),
                        color = RelayColors.Amber
                    )
                }
                book.genre?.takeIf { it.isNotBlank() }?.let { genre ->
                    Surface(
                        color = Color(0x55121216),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color(0x22D4AF6A))
                    ) {
                        Text(
                            text = genre.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.6.sp
                            ),
                            color = RelayColors.Amber,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverImage(
                    url = book.coverUrl,
                    contentDescription = book.title,
                    cornerRadius = 14.dp,
                    iconSize = 36.dp,
                    showBorder = false,
                    modifier = Modifier.size(104.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = if (book.author.isNotBlank()) "${book.author} - ${shortTitle(book.title)}" else shortTitle(book.title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = RelayColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val playInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = onFindMagnet,
                            interactionSource = playInteraction,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RelayColors.Amber,
                                contentColor = RelayColors.OnAmber
                            ),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                            modifier = Modifier
                                .height(40.dp)
                                .pressFeedback(playInteraction, pressedScale = 0.96f)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Find magnet", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }

                        Surface(
                            color = Color(0x88242228),
                            border = GlassBorder,
                            shape = CircleShape,
                            modifier = Modifier
                                .height(40.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDetails)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = RelayColors.TextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Details",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = RelayColors.TextPrimary,
                                    maxLines = 1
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
private fun ContinueListeningCard(
    book: AudiobookEntity,
    onPlay: () -> Unit,
    onDismiss: () -> Unit
) {
    val progress = if (book.durationMs > 0L) {
        (book.positionMs.toFloat() / book.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val pct = (progress * 100).toInt()
    val meta = if (book.durationMs > 0L) {
        "$pct% · ${formatTimestamp(book.positionMs)}"
    } else {
        book.author.ifBlank { "Ready to play" }
    }
    val interaction = remember { MutableInteractionSource() }

    Surface(
        color = RelayColors.SurfaceCard,
        border = GlassBorder,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .width(264.dp)
            .pressFeedback(interaction, pressedScale = 0.98f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onPlay)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CoverImage(
                    url = book.coverUrl,
                    contentDescription = book.title,
                    cornerRadius = 10.dp,
                    iconSize = 20.dp,
                    decodeSizePx = 180,
                    showBorder = false,
                    modifier = Modifier.size(54.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                        color = RelayColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = RelayColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(RelayColors.SurfaceHigh)
                            .clickable(onClick = onDismiss)
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Hide",
                            tint = RelayColors.TextTertiary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(RelayColors.AmberSoft)
                            .clickable(onClick = onPlay)
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Play",
                            tint = RelayColors.Amber,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            RelayProgressBar(
                progress = progress,
                color = RelayColors.Amber,
                trackColor = RelayColors.SurfaceHighest,
                height = 2.5.dp
            )
        }
    }
}

@Composable
private fun RankedDiscoverBookCard(
    rank: Int,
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            CoverImage(
                url = book.coverUrl,
                contentDescription = book.title,
                cornerRadius = 14.dp,
                iconSize = 36.dp,
                decodeSizePx = 360,
                showBorder = false,
                modifier = Modifier.fillMaxSize()
            )
            // Numbered rank badge (#1, #2, #3...) matching screenshot 2
            Surface(
                color = Color(0xDCEAE5DC),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            ) {
                Text(
                    text = "#$rank",
                    style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 10.sp),
                    color = Color(0xFF1A1713),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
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
                    cornerRadius = 16.dp,
                    iconSize = 36.dp,
                    showBorder = false,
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
                        book.genre?.takeIf { it.isNotBlank() }?.let { RelayBadgePill(it) }
                        book.releaseDate?.takeIf { it.isNotBlank() }?.let { RelayBadgePill(it) }
                    }
                }
            }

            if (!book.summary.isNullOrBlank()) {
                Surface(
                    color = RelayColors.SurfaceCard,
                    border = GlassBorder,
                    shape = RoundedCornerShape(16.dp),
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
                    Text("Want to Listen", maxLines = 1)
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
                                shape = RoundedCornerShape(16.dp),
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
