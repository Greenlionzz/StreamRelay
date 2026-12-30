package com.streamrelay.torrent.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarHalf
import androidx.compose.material.icons.outlined.StarOutline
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.streamrelay.torrent.core.discover.BookInfoResult
import com.streamrelay.torrent.core.discover.BookRatingBreakdown
import com.streamrelay.torrent.core.discover.BookReview
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.tabular
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.floor

/**
 * Shared Book Details bottom sheet used by both Discover and Library.
 * Shows instant local info immediately, then hydrates live ratings (overall/story/performance +
 * star distribution), runtime, publisher, synopsis, and listener reviews from Audible / Open Library,
 * with a one-tap link to Goodreads.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookInfoSheet(
    title: String,
    author: String,
    coverUrl: String?,
    genre: String? = null,
    releaseDate: String? = null,
    summary: String? = null,
    narrator: String? = null,
    seriesLabel: String? = null,
    asin: String? = null,
    progressFraction: Float? = null,
    progressLabel: String? = null,
    onLookupBookInfo: suspend (title: String, author: String, asin: String?) -> BookInfoResult?,
    onDismiss: () -> Unit,
    primaryActions: @Composable () -> Unit
) {
    val context = LocalContext.current
    var info by remember(title, author, asin) { mutableStateOf<BookInfoResult?>(null) }
    var isLoading by remember(title, author, asin) { mutableStateOf(true) }
    var synopsisExpanded by remember(title, author) { mutableStateOf(false) }

    LaunchedEffect(title, author, asin) {
        isLoading = true
        info = runCatching { onLookupBookInfo(title, author, asin) }.getOrNull()
        isLoading = false
    }

    val effectiveCover = coverUrl?.takeIf { it.isNotBlank() } ?: info?.coverUrl
    val effectiveAuthor = author.takeIf { it.isNotBlank() } ?: info?.author.orEmpty()
    val effectiveNarrator = narrator?.takeIf { it.isNotBlank() } ?: info?.narrator.orEmpty()
    val effectiveSeries = seriesLabel?.takeIf { it.isNotBlank() } ?: info?.seriesName?.let { s ->
        val idx = info?.seriesIndex
        if (idx != null) {
            val formattedIdx = if (idx % 1f == 0f) idx.toInt().toString() else idx.toString()
            "$s #$formattedIdx"
        } else {
            s
        }
    }
    val effectiveGenre = genre?.takeIf { it.isNotBlank() } ?: info?.genre
    val effectiveDate = releaseDate?.takeIf { it.isNotBlank() }
        ?: info?.releaseDate
        ?: info?.releaseYear?.toString()
    val effectiveSummary = info?.summary?.takeIf { it.isNotBlank() } ?: summary?.takeIf { it.isNotBlank() }

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header: Cover + title/author/narrator/pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top
            ) {
                CoverImage(
                    url = effectiveCover,
                    contentDescription = title,
                    cornerRadius = 16.dp,
                    iconSize = 36.dp,
                    showBorder = false,
                    modifier = Modifier.size(116.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = RelayColors.TextPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (effectiveAuthor.isNotBlank()) {
                        Text(
                            text = effectiveAuthor,
                            style = MaterialTheme.typography.titleSmall,
                            color = RelayColors.Amber,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (effectiveNarrator.isNotBlank()) {
                        Text(
                            text = "Narrated by $effectiveNarrator",
                            style = MaterialTheme.typography.labelSmall,
                            color = RelayColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!effectiveSeries.isNullOrBlank()) {
                        Text(
                            text = effectiveSeries,
                            style = MaterialTheme.typography.labelSmall,
                            color = RelayColors.TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        effectiveGenre?.takeIf { it.isNotBlank() }?.let { RelayBadgePill(it) }
                        info?.runtimeMinutes?.let { RelayBadgePill(formatRuntime(it)) }
                        effectiveDate?.takeIf { it.isNotBlank() }?.let { RelayBadgePill(it.take(4)) }
                        info?.formatType?.takeIf { it.isNotBlank() }?.let { RelayBadgePill(it) }
                    }
                }
            }

            // Optional Library listening progress bar
            if (progressFraction != null && !progressLabel.isNullOrBlank()) {
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Listening progress",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.TextTertiary
                            )
                            Text(
                                text = progressLabel,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = RelayColors.Amber
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(RelayColors.SurfaceHigh)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(RelayColors.Amber)
                            )
                        }
                    }
                }
            }

            // Pinned primary actions slot (Find Magnet / Want to Listen, or Play / Options)
            primaryActions()

            // Ratings section
            val audibleRating = info?.rating
            val olRating = info?.openLibraryRating
            when {
                isLoading -> {
                    Surface(
                        color = RelayColors.SurfaceCard,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = RelayColors.Amber,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Loading ratings & reviews…",
                                style = MaterialTheme.typography.labelMedium,
                                color = RelayColors.TextSecondary
                            )
                        }
                    }
                }

                audibleRating != null -> {
                    AudibleRatingCard(audibleRating)
                }

                olRating != null -> {
                    OpenLibraryRatingCard(
                        rating = olRating,
                        count = info?.openLibraryRatingsCount ?: 0
                    )
                }
            }

            // About / Synopsis
            if (!effectiveSummary.isNullOrBlank()) {
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                        .clickable { synopsisExpanded = !synopsisExpanded }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "About this book",
                            style = MaterialTheme.typography.titleSmall,
                            color = RelayColors.TextPrimary
                        )
                        Text(
                            text = effectiveSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = RelayColors.TextSecondary,
                            maxLines = if (synopsisExpanded) Int.MAX_VALUE else 6,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (effectiveSummary.length > 260) {
                            Text(
                                text = if (synopsisExpanded) "Show less" else "Read more",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.Amber
                            )
                        }
                    }
                }
            }

            // Extra book facts (publisher, language, first published, pages)
            val facts = buildList {
                info?.publisher?.takeIf { it.isNotBlank() }?.let { add("Publisher" to it) }
                info?.language?.takeIf { it.isNotBlank() }?.let { add("Language" to it) }
                info?.firstPublishYear?.let { add("First published" to it.toString()) }
                info?.pagesMedian?.let { add("Pages" to it.toString()) }
            }
            if (facts.isNotEmpty() || !info?.subjects.isNullOrEmpty()) {
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (facts.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                facts.forEach { (label, value) ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = RelayColors.TextTertiary
                                        )
                                        Text(
                                            text = value,
                                            style = MaterialTheme.typography.bodyMedium.tabular(),
                                            color = RelayColors.TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                        if (!info?.subjects.isNullOrEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                info?.subjects.orEmpty().forEach { subject ->
                                    RelayBadgePill(subject)
                                }
                            }
                        }
                    }
                }
            }

            // Listener Reviews
            val reviews = info?.reviews.orEmpty()
            if (reviews.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Listener reviews",
                            style = MaterialTheme.typography.titleSmall,
                            color = RelayColors.TextPrimary
                        )
                        Text(
                            text = "Audible",
                            style = MaterialTheme.typography.labelSmall,
                            color = RelayColors.TextTertiary
                        )
                    }
                    reviews.forEach { review ->
                        ReviewCard(review)
                    }
                }
            }

            // One-tap Goodreads browser link (since Goodreads retired its public API)
            FilledTonalButton(
                onClick = {
                    val query = listOf(title, effectiveAuthor)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
                    val uri = Uri.parse("https://www.goodreads.com/search?q=$encoded")
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                },
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = RelayColors.SurfaceHigh,
                    contentColor = RelayColors.TextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("View on Goodreads")
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun AudibleRatingCard(rating: BookRatingBreakdown) {
    val nf = remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }
    val totalBars = (rating.fiveStarCount + rating.fourStarCount + rating.threeStarCount +
        rating.twoStarCount + rating.oneStarCount).coerceAtLeast(1)

    Surface(
        color = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", rating.overallAverage),
                        style = MaterialTheme.typography.headlineMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = RelayColors.TextPrimary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        StarRow(rating.overallAverage, sizeDp = 15)
                        val countParts = buildList {
                            if (rating.numRatings > 0) add("${nf.format(rating.numRatings)} ratings")
                            if (rating.numReviews > 0) add("${nf.format(rating.numReviews)} reviews")
                        }
                        if (countParts.isNotEmpty()) {
                            Text(
                                text = countParts.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = RelayColors.TextTertiary
                            )
                        }
                    }
                }
                RelayBadgePill("Audible")
            }

            if (rating.storyAverage != null || rating.performanceAverage != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rating.storyAverage?.let { s ->
                        SubScorePill("Story", String.format(Locale.US, "%.1f", s))
                    }
                    rating.performanceAverage?.let { p ->
                        SubScorePill("Performance", String.format(Locale.US, "%.1f", p))
                    }
                }
            }

            if (totalBars > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    StarBarRow(5, rating.fiveStarCount, totalBars)
                    StarBarRow(4, rating.fourStarCount, totalBars)
                    StarBarRow(3, rating.threeStarCount, totalBars)
                    StarBarRow(2, rating.twoStarCount, totalBars)
                    StarBarRow(1, rating.oneStarCount, totalBars)
                }
            }
        }
    }
}

@Composable
private fun OpenLibraryRatingCard(rating: Double, count: Int) {
    val nf = remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }
    Surface(
        color = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%.1f", rating),
                    style = MaterialTheme.typography.headlineMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = RelayColors.TextPrimary
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    StarRow(rating, sizeDp = 15)
                    if (count > 0) {
                        Text(
                            text = "${nf.format(count)} ratings",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = RelayColors.TextTertiary
                        )
                    }
                }
            }
            RelayBadgePill("Open Library")
        }
    }
}

@Composable
private fun SubScorePill(label: String, value: String) {
    Surface(
        color = RelayColors.SurfaceHigh,
        shape = CircleShape
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = RelayColors.TextSecondary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = RelayColors.Amber
            )
        }
    }
}

@Composable
private fun StarBarRow(stars: Int, count: Int, total: Int) {
    val fraction = (count.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "$stars",
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = RelayColors.TextSecondary,
            modifier = Modifier.width(12.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(CircleShape)
                .background(RelayColors.SurfaceHigh)
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(RelayColors.Amber)
                )
            }
        }
        Text(
            text = "${(fraction * 100f).toInt()}%",
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = RelayColors.TextTertiary,
            modifier = Modifier.width(30.dp)
        )
    }
}

@Composable
private fun StarRow(rating: Double, sizeDp: Int) {
    val clamped = rating.coerceIn(0.0, 5.0)
    val full = floor(clamped).toInt()
    val hasHalf = (clamped - full) >= 0.35 && (clamped - full) < 0.85
    val adjustedFull = if ((clamped - full) >= 0.85) full + 1 else full
    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        for (i in 1..5) {
            val icon = when {
                i <= adjustedFull -> Icons.Filled.Star
                i == adjustedFull + 1 && hasHalf -> Icons.Filled.StarHalf
                else -> Icons.Outlined.StarOutline
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (i <= adjustedFull || (i == adjustedFull + 1 && hasHalf)) {
                    RelayColors.Amber
                } else {
                    RelayColors.TextTertiary
                },
                modifier = Modifier.size(sizeDp.dp)
            )
        }
    }
}

@Composable
private fun ReviewCard(review: BookReview) {
    var expanded by remember(review.title, review.authorName, review.submissionDate) {
        mutableStateOf(false)
    }
    Surface(
        color = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clickable { expanded = !expanded }
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                review.overallRating?.let { StarRow(it.toDouble(), sizeDp = 13) }
                review.submissionDate?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = RelayColors.TextTertiary
                    )
                }
            }
            if (review.title.isNotBlank()) {
                Text(
                    text = review.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = RelayColors.TextPrimary,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = review.body,
                style = MaterialTheme.typography.bodySmall,
                color = RelayColors.TextSecondary,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = review.authorName,
                    style = MaterialTheme.typography.labelSmall,
                    color = RelayColors.TextTertiary
                )
                if (review.body.length > 180) {
                    Text(
                        text = if (expanded) "Show less" else "Read more",
                        style = MaterialTheme.typography.labelSmall,
                        color = RelayColors.Amber
                    )
                }
            }
        }
    }
}

private fun formatRuntime(totalMinutes: Int): String {
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return when {
        hours > 0 && mins > 0 -> "${hours}h ${mins}m"
        hours > 0 -> "${hours}h"
        else -> "${mins}m"
    }
}
