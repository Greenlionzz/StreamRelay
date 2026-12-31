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
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.streamrelay.torrent.core.sources.TrackerScrapeSummary
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.ui.library.formatTimestamp
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.core.discover.BookInfoResult
import com.streamrelay.torrent.ui.components.BookInfoSheet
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
    onCheckSeeders: (SourceResult, Boolean) -> Unit = { _, _ -> },
    onDismissSeedersDialog: () -> Unit = {},
    onLookupBookInfo: suspend (String, String, String?) -> BookInfoResult? = { _, _, _ -> null },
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
                onLookupBookInfo = onLookupBookInfo,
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
            trackerScrapes = state.trackerScrapes,
            checkingSeederUrls = state.checkingSeederUrls,
            activeSeederResult = state.activeSeederResult,
            activeSeederError = state.activeSeederError,
            onCheckSeeders = onCheckSeeders,
            onDismissSeedersDialog = onDismissSeedersDialog,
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
                        shape = CircleShape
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

@Composable
private fun BookDetailSheet(
    book: DiscoverBook,
    onLookupBookInfo: suspend (String, String, String?) -> BookInfoResult?,
    onDismiss: () -> Unit,
    onSaveWantToRead: () -> Unit,
    onFindMagnet: () -> Unit
) {
    BookInfoSheet(
        title = book.title,
        author = book.author,
        coverUrl = book.coverUrl,
        genre = book.genre,
        releaseDate = book.releaseDate,
        summary = book.summary,
        onLookupBookInfo = onLookupBookInfo,
        onDismiss = onDismiss,
        primaryActions = {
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
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceResultsSheet(
    bundle: SourceSearchBundle,
    isSearching: Boolean,
    resolvingUrl: String?,
    error: String?,
    trackerScrapes: Map<String, TrackerScrapeSummary> = emptyMap(),
    checkingSeederUrls: Set<String> = emptySet(),
    activeSeederResult: SourceResult? = null,
    activeSeederError: String? = null,
    onCheckSeeders: (SourceResult, Boolean) -> Unit = { _, _ -> },
    onDismissSeedersDialog: () -> Unit = {},
    onSelect: (SourceResult) -> Unit,
    onDismiss: () -> Unit
) {
    activeSeederResult?.let { target ->
        ActiveSeedersDialog(
            result = target,
            summary = trackerScrapes[target.detailUrl],
            isChecking = target.detailUrl in checkingSeederUrls,
            error = activeSeederError,
            onRefresh = { onCheckSeeders(target, true) },
            onSelect = { onSelect(target) },
            onDismiss = onDismissSeedersDialog
        )
    }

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
                            val isCheckingSeeders = result.detailUrl in checkingSeederUrls
                            val scrape = trackerScrapes[result.detailUrl]
                            val displayedSeeders = scrape?.activeSeeders ?: result.seeders
                            val isLiveCount = scrape?.activeSeeders != null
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
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                                        }
                                    }
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (isResolving) {
                                            CircularProgressIndicator(
                                                color = RelayColors.Amber,
                                                modifier = Modifier
                                                    .padding(horizontal = 20.dp, vertical = 8.dp)
                                                    .size(22.dp),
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
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                                onClick = { onSelect(result) }
                                            ) {
                                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Get", maxLines = 1)
                                            }
                                        }
                                        SeederStatusPill(
                                            seeders = displayedSeeders,
                                            isLive = isLiveCount,
                                            isChecking = isCheckingSeeders,
                                            onClick = { onCheckSeeders(result, false) }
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

@Composable
private fun SeederStatusPill(
    seeders: Int?,
    isLive: Boolean,
    isChecking: Boolean,
    onClick: () -> Unit
) {
    val (bg, fg) = when {
        isChecking -> RelayColors.SurfaceHigh to RelayColors.TextSecondary
        seeders == null -> RelayColors.SurfaceHigh to RelayColors.TextSecondary
        seeders >= 5 -> RelayColors.EmeraldSoft to RelayColors.Emerald
        seeders >= 1 -> RelayColors.AmberSoft to RelayColors.Amber
        else -> RelayColors.CoralSoft to RelayColors.Coral
    }
    Surface(
        color = bg,
        shape = CircleShape,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isChecking) {
                CircularProgressIndicator(
                    color = RelayColors.Amber,
                    modifier = Modifier.size(11.dp),
                    strokeWidth = 1.6.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Groups,
                    contentDescription = "Check active seeders",
                    tint = fg,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = when {
                    isChecking -> "Checking"
                    seeders == null -> "Seeders"
                    isLive -> "$seeders live"
                    else -> "$seeders seeds"
                },
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ActiveSeedersDialog(
    result: SourceResult,
    summary: TrackerScrapeSummary?,
    isChecking: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onSelect: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Active Seeders",
                    style = MaterialTheme.typography.titleLarge,
                    color = RelayColors.TextPrimary
                )
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = RelayColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isChecking && summary == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = RelayColors.Amber,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Checking trackers…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = RelayColors.TextSecondary
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val seedColor = when {
                            summary?.activeSeeders == null -> RelayColors.TextPrimary
                            summary.activeSeeders >= 5 -> RelayColors.Emerald
                            summary.activeSeeders >= 1 -> RelayColors.Amber
                            else -> RelayColors.Coral
                        }
                        SeederMetricTile(
                            label = "Seeders",
                            value = summary?.activeSeeders?.toString() ?: "—",
                            valueColor = seedColor,
                            modifier = Modifier.weight(1f)
                        )
                        SeederMetricTile(
                            label = "Leechers",
                            value = summary?.leechers?.toString() ?: "—",
                            valueColor = RelayColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        SeederMetricTile(
                            label = "Done",
                            value = summary?.completedDownloads?.toString() ?: "—",
                            valueColor = RelayColors.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    result.seeders?.let { reported ->
                        Text(
                            text = "${result.sourceName} listed: $reported seeders",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = RelayColors.TextTertiary
                        )
                    }

                    error?.let {
                        Surface(
                            color = RelayColors.CoralSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = RelayColors.Coral,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (summary != null && summary.trackers.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            summary.trackers.forEach { tracker ->
                                Surface(
                                    color = RelayColors.SurfaceHigh,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = tracker.host,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = RelayColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (tracker.latencyMs > 0L) {
                                                Text(
                                                    text = "${tracker.latencyMs} ms",
                                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                                    color = RelayColors.TextTertiary
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        if (tracker.ok) {
                                            Text(
                                                text = "${tracker.seeders} S · ${tracker.leechers ?: 0} L",
                                                style = MaterialTheme.typography.labelMedium.tabular(),
                                                color = if ((tracker.seeders ?: 0) > 0) RelayColors.Emerald else RelayColors.Coral
                                            )
                                        } else {
                                            Text(
                                                text = tracker.error ?: "Unavailable",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = RelayColors.TextTertiary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (!isChecking && error == null && summary != null) {
                        Text(
                            text = "No trackers responded for this torrent.",
                            style = MaterialTheme.typography.bodySmall,
                            color = RelayColors.TextSecondary
                        )
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = RelayColors.TextSecondary)
                }
                TextButton(
                    enabled = !isChecking,
                    onClick = onRefresh
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = RelayColors.Amber)
                    Spacer(Modifier.width(4.dp))
                    Text(if (isChecking) "Checking…" else "Refresh", color = RelayColors.Amber)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSelect,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RelayColors.Amber,
                    contentColor = RelayColors.OnAmber
                )
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Get")
            }
        }
    )
}

@Composable
private fun SeederMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = RelayColors.SurfaceHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.tabular(),
                color = valueColor,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = RelayColors.TextTertiary,
                maxLines = 1
            )
        }
    }
}
