package com.streamrelay.torrent.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamrelay.torrent.core.discover.RichBookMetadata
import com.streamrelay.torrent.core.player.AudioChapter
import com.streamrelay.torrent.core.player.ChapterCodec
import com.streamrelay.torrent.core.player.PlayerState
import com.streamrelay.torrent.core.player.SleepTimerLogic
import com.streamrelay.torrent.core.stats.StatsSummary
import com.streamrelay.torrent.data.local.AudiobookEntity
import com.streamrelay.torrent.data.local.CollectionEntity
import com.streamrelay.torrent.data.local.ListenEventEntity
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.RelayProgressBar
import com.streamrelay.torrent.ui.theme.RelayTextField
import com.streamrelay.torrent.ui.theme.tabular
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// 1. Advanced Sleep Timer Sheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SleepTimerSheet(
    playerState: PlayerState,
    onSetSleepTimer: (Int) -> Unit,
    onExtend: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val active = playerState.sleepTimerRemainingMs > 0L || playerState.sleepMode != SleepTimerLogic.MODE_OFF
    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Sleep Timer", style = MaterialTheme.typography.headlineSmall, color = RelayColors.TextPrimary)
                if (active) {
                    TextButton(onClick = { onSetSleepTimer(0); onDismiss() }) {
                        Text("Turn off", color = RelayColors.Coral)
                    }
                }
            }

            if (active) {
                Surface(
                    color = RelayColors.AmberSoft,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Bedtime, contentDescription = null, tint = RelayColors.AmberBright)
                            Column {
                                Text(
                                    text = when {
                                        playerState.sleepMode == SleepTimerLogic.MODE_END_OF_CHAPTER -> "End of chapter"
                                        playerState.sleepMode == SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER -> "End of next chapter"
                                        playerState.sleepTimerRemainingMs > 0L -> formatTimestamp(playerState.sleepTimerRemainingMs)
                                        else -> "Active"
                                    },
                                    style = MaterialTheme.typography.titleMedium.tabular(),
                                    color = RelayColors.AmberBright
                                )
                                Text(
                                    text = if (playerState.autoSleepArmed) "Auto-armed for bedtime window" else "Fades out smoothly before pausing",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RelayColors.TextSecondary
                                )
                            }
                        }
                        if (playerState.sleepTimerRemainingMs > 0L) {
                            FilledTonalButton(
                                onClick = { onExtend(5) },
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = RelayColors.SurfaceCard,
                                    contentColor = RelayColors.AmberBright
                                )
                            ) {
                                Text("+5m")
                            }
                        }
                    }
                }
            }

            Text("Duration", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(10, 15, 30, 45, 60, 90).forEach { min ->
                    RelayPillChip(
                        label = "$min min",
                        selected = playerState.sleepMode == min && playerState.sleepTimerRemainingMs > 0L,
                        onClick = { onSetSleepTimer(min); onDismiss() },
                        unselectedContainer = RelayColors.SurfaceHigh
                    )
                }
            }

            Text("Chapter boundary", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { onSetSleepTimer(SleepTimerLogic.MODE_END_OF_CHAPTER); onDismiss() },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (playerState.sleepMode == SleepTimerLogic.MODE_END_OF_CHAPTER) RelayColors.AmberSoft else RelayColors.SurfaceHigh,
                        contentColor = if (playerState.sleepMode == SleepTimerLogic.MODE_END_OF_CHAPTER) RelayColors.AmberBright else RelayColors.TextPrimary
                    ),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("End of chapter", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = { onSetSleepTimer(SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER); onDismiss() },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (playerState.sleepMode == SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER) RelayColors.AmberSoft else RelayColors.SurfaceHigh,
                        contentColor = if (playerState.sleepMode == SleepTimerLogic.MODE_END_OF_NEXT_CHAPTER) RelayColors.AmberBright else RelayColors.TextPrimary
                    ),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("Next chapter", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// 2. Listen History / Playback Recovery Sheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListenHistorySheet(
    events: List<ListenEventEntity>,
    onJumpToEvent: (ListenEventEntity) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()) }
    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Listen History", style = MaterialTheme.typography.headlineSmall, color = RelayColors.TextPrimary)
                if (events.isNotEmpty()) {
                    TextButton(onClick = onClear) {
                        Text("Clear", color = RelayColors.TextTertiary)
                    }
                }
            }
            Text(
                text = "Tap any moment to recover your spot after a jump or sleep pause.",
                style = MaterialTheme.typography.bodySmall,
                color = RelayColors.TextSecondary
            )

            if (events.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No playback events recorded yet", color = RelayColors.TextTertiary)
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                ) {
                    items(events, key = { it.id }) { ev ->
                        val dotColor = when (ev.eventType) {
                            ListenEventEntity.TYPE_SLEEP_PAUSE -> RelayColors.Coral
                            ListenEventEntity.TYPE_SYNC_APPLIED -> RelayColors.Cyan
                            ListenEventEntity.TYPE_FINISHED -> RelayColors.Emerald
                            else -> RelayColors.Amber
                        }
                        Surface(
                            color = RelayColors.SurfaceCard,
                            shape = RoundedCornerShape(14.dp),
                            onClick = { onJumpToEvent(ev); onDismiss() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = ev.bookTitle.ifBlank { "Audiobook" },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = RelayColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${ev.note ?: ev.eventType} · ${timeFmt.format(Date(ev.createdAt))}",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = RelayColors.TextTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                RelayBadgePill(
                                    text = formatTimestamp(ev.positionMs),
                                    containerColor = RelayColors.SurfaceHigh,
                                    contentColor = RelayColors.AmberBright
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// 3. Chapter Editor & Audnexus Lookup Sheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChapterEditorSheet(
    book: AudiobookEntity,
    initialChapters: List<AudioChapter>,
    isFetching: Boolean,
    hasM4bTrack: Boolean = false,
    isExtractingM4b: Boolean = false,
    onFetchAudnexus: (String?) -> Unit,
    onExtractM4b: () -> Unit = {},
    onSave: (List<AudioChapter>) -> Unit,
    onDismiss: () -> Unit
) {
    var asinInput by remember(book.id, book.asin) { mutableStateOf(book.asin.orEmpty()) }
    val draft = remember(book.id, initialChapters) {
        mutableStateListOf<Pair<String, String>>().apply {
            initialChapters.forEach { add(it.title to ChapterCodec.formatMs(it.startMs)) }
        }
    }
    val anyBusy = isFetching || isExtractingM4b

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Chapters", style = MaterialTheme.typography.headlineSmall, color = RelayColors.TextPrimary)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RelayTextField(
                    value = asinInput,
                    onValueChange = { asinInput = it },
                    placeholder = "Audible ASIN (optional)",
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    enabled = !anyBusy,
                    onClick = { onFetchAudnexus(asinInput.takeIf { it.isNotBlank() }) },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.AmberSoft,
                        contentColor = RelayColors.AmberBright
                    ),
                    modifier = Modifier.height(48.dp)
                ) {
                    if (isFetching) {
                        CircularProgressIndicator(
                            color = RelayColors.AmberBright,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Text("Lookup")
                    }
                }
            }

            if (hasM4bTrack) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(
                        enabled = !anyBusy,
                        onClick = onExtractM4b,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = RelayColors.SurfaceHigh,
                            contentColor = RelayColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        if (isExtractingM4b) {
                            CircularProgressIndicator(
                                color = RelayColors.AmberBright,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Reading M4B chapters…")
                        } else {
                            Text("Read chapters from M4B file")
                        }
                    }
                    Text(
                        text = "Optional — reads embedded markers directly from Telegram (only metadata, not the full file).",
                        style = MaterialTheme.typography.labelSmall,
                        color = RelayColors.TextTertiary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(290.dp)
            ) {
                itemsIndexed(draft) { idx, (title, start) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RelayTextField(
                            value = title,
                            onValueChange = { draft[idx] = it to start },
                            placeholder = "Chapter ${idx + 1}",
                            modifier = Modifier.weight(1f)
                        )
                        RelayTextField(
                            value = start,
                            onValueChange = { draft[idx] = title to it },
                            placeholder = "0:00",
                            modifier = Modifier.width(88.dp)
                        )
                        IconButton(onClick = { draft.removeAt(idx) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove chapter", tint = RelayColors.TextTertiary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { draft.add("Chapter ${draft.size + 1}" to "0:00") },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.SurfaceHigh,
                        contentColor = RelayColors.TextPrimary
                    ),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add")
                }
                Button(
                    onClick = {
                        val parsed = draft.mapNotNull { (t, s) ->
                            val ms = ChapterCodec.parseTimestampToMs(s) ?: return@mapNotNull null
                            t.trim().ifBlank { "Chapter" } to ms
                        }.sortedBy { it.second }
                        val chapters = parsed.mapIndexed { idx, (t, startMs) ->
                            val nextStart = parsed.getOrNull(idx + 1)?.second
                            val len = if (nextStart != null) (nextStart - startMs).coerceAtLeast(0L) else 0L
                            AudioChapter(title = t, startMs = startMs, lengthMs = len, trackIndex = 0)
                        }
                        onSave(chapters)
                        onDismiss()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RelayColors.Amber,
                        contentColor = RelayColors.OnAmber
                    ),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("Save")
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// 4. Multi-Provider Book Metadata Editor Sheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookMetadataEditorSheet(
    book: AudiobookEntity,
    onLookupMetadata: suspend (String, String) -> List<RichBookMetadata>,
    onSave: (
        title: String,
        author: String,
        narrator: String,
        seriesName: String?,
        seriesIndex: Float?,
        releaseYear: Int?,
        genre: String?,
        summary: String?,
        coverUrl: String?,
        asin: String?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(book.id) { mutableStateOf(book.title) }
    var author by remember(book.id) { mutableStateOf(book.author) }
    var narrator by remember(book.id) { mutableStateOf(book.narrator) }
    var seriesName by remember(book.id) { mutableStateOf(book.seriesName.orEmpty()) }
    var seriesIndex by remember(book.id) { mutableStateOf(book.seriesIndex?.toString()?.removeSuffix(".0").orEmpty()) }
    var year by remember(book.id) { mutableStateOf(book.releaseYear?.toString().orEmpty()) }
    var genre by remember(book.id) { mutableStateOf(book.genre.orEmpty()) }
    var asin by remember(book.id) { mutableStateOf(book.asin.orEmpty()) }
    var summary by remember(book.id) { mutableStateOf(book.summary.orEmpty()) }
    var coverUrl by remember(book.id) { mutableStateOf(book.coverUrl) }

    var matches by remember { mutableStateOf<List<RichBookMetadata>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Edit Book Details", style = MaterialTheme.typography.headlineSmall, color = RelayColors.TextPrimary)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverImage(
                    url = coverUrl,
                    contentDescription = title,
                    cornerRadius = 12.dp,
                    showBorder = false,
                    modifier = Modifier.size(width = 72.dp, height = 104.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        enabled = title.isNotBlank() && !isSearching,
                        onClick = {
                            scope.launch {
                                isSearching = true
                                status = "Searching Audible, iTunes & Open Library…"
                                val res = runCatching { onLookupMetadata(title, author) }.getOrDefault(emptyList())
                                matches = res
                                isSearching = false
                                status = if (res.isEmpty()) "No matches found" else "Tap a match below to apply"
                            }
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = RelayColors.AmberSoft,
                            contentColor = RelayColors.AmberBright
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isSearching) {
                            CircularProgressIndicator(color = RelayColors.AmberBright, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Searching…")
                        } else {
                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Find Metadata & Cover")
                        }
                    }
                    status?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = RelayColors.TextTertiary)
                    }
                }
            }

            if (matches.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    matches.forEach { m ->
                        Surface(
                            color = RelayColors.SurfaceCard,
                            shape = RoundedCornerShape(14.dp),
                            onClick = {
                                title = m.title.ifBlank { title }
                                if (m.author.isNotBlank()) author = m.author
                                if (m.narrator.isNotBlank()) narrator = m.narrator
                                if (!m.seriesName.isNullOrBlank()) seriesName = m.seriesName
                                if (m.seriesIndex != null) seriesIndex = m.seriesIndex.toString().removeSuffix(".0")
                                if (m.releaseYear != null) year = m.releaseYear.toString()
                                if (!m.genre.isNullOrBlank()) genre = m.genre
                                if (!m.summary.isNullOrBlank()) summary = m.summary
                                if (!m.coverUrl.isNullOrBlank()) coverUrl = m.coverUrl
                                if (!m.asin.isNullOrBlank()) asin = m.asin
                                status = "Applied from ${m.provider}"
                            },
                            modifier = Modifier.width(140.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CoverImage(
                                    url = m.coverUrl,
                                    contentDescription = m.title,
                                    cornerRadius = 8.dp,
                                    showBorder = false,
                                    modifier = Modifier.fillMaxWidth().height(120.dp)
                                )
                                RelayBadgePill(
                                    text = m.provider,
                                    containerColor = RelayColors.AmberSoft,
                                    contentColor = RelayColors.AmberBright
                                )
                                Text(m.title, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            RelayTextField(value = title, onValueChange = { title = it }, placeholder = "Title", modifier = Modifier.fillMaxWidth())
            RelayTextField(value = author, onValueChange = { author = it }, placeholder = "Author", modifier = Modifier.fillMaxWidth())
            RelayTextField(value = narrator, onValueChange = { narrator = it }, placeholder = "Narrator", modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RelayTextField(value = seriesName, onValueChange = { seriesName = it }, placeholder = "Series", modifier = Modifier.weight(1f))
                RelayTextField(value = seriesIndex, onValueChange = { seriesIndex = it }, placeholder = "Book #", modifier = Modifier.width(92.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RelayTextField(value = year, onValueChange = { year = it }, placeholder = "Year", modifier = Modifier.width(100.dp))
                RelayTextField(value = genre, onValueChange = { genre = it }, placeholder = "Genre", modifier = Modifier.weight(1f))
            }
            RelayTextField(value = asin, onValueChange = { asin = it }, placeholder = "Audible ASIN (for chapters)", modifier = Modifier.fillMaxWidth())
            RelayTextField(
                value = summary,
                onValueChange = { summary = it },
                placeholder = "Summary",
                singleLine = false,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    onSave(
                        title,
                        author,
                        narrator,
                        seriesName,
                        seriesIndex.toFloatOrNull(),
                        year.toIntOrNull(),
                        genre,
                        summary,
                        coverUrl,
                        asin
                    )
                    onDismiss()
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RelayColors.Amber,
                    contentColor = RelayColors.OnAmber
                ),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Save Details")
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// 5. Listening Stats & Goals Sheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun StatsSheet(
    stats: StatsSummary,
    yearlyBookGoal: Int,
    dailyMinutesGoal: Int,
    onUpdateGoals: (Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val yearHours = stats.yearMinutes / 60f
    var editingGoals by remember { mutableStateOf(false) }

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Listening Stats", style = MaterialTheme.typography.headlineSmall, color = RelayColors.TextPrimary)
                TextButton(onClick = { editingGoals = !editingGoals }) {
                    Text(if (editingGoals) "Done" else "Goals", color = RelayColors.Amber)
                }
            }

            // Hero readout
            Surface(
                color = RelayColors.SurfaceCard,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "This year",
                        style = MaterialTheme.typography.labelMedium,
                        color = RelayColors.TextSecondary
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f hrs", yearHours),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = FontFamily.Serif,
                            fontSize = 38.sp,
                            lineHeight = 42.sp,
                            fontWeight = FontWeight.Normal
                        ).tabular(),
                        color = RelayColors.AmberBright
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RelayBadgePill(
                            text = "${stats.currentStreakDays}d streak",
                            containerColor = RelayColors.AmberSoft,
                            contentColor = RelayColors.AmberBright
                        )
                        RelayBadgePill(
                            text = "${stats.weekMinutes}m this week",
                            containerColor = RelayColors.SurfaceHigh,
                            contentColor = RelayColors.TextSecondary
                        )
                        RelayBadgePill(
                            text = "${stats.finishedThisYear} finished",
                            containerColor = RelayColors.EmeraldSoft,
                            contentColor = RelayColors.Emerald
                        )
                    }
                }
            }

            // Goals progress cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Daily goal", style = MaterialTheme.typography.labelSmall, color = RelayColors.TextSecondary)
                        Text(
                            "${stats.todayMinutes} / ${dailyMinutesGoal}m",
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            color = RelayColors.TextPrimary
                        )
                        RelayProgressBar(
                            progress = (stats.todayMinutes.toFloat() / dailyMinutesGoal.coerceAtLeast(1)).coerceIn(0f, 1f),
                            color = RelayColors.Amber,
                            height = 6.dp
                        )
                    }
                }
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Yearly books", style = MaterialTheme.typography.labelSmall, color = RelayColors.TextSecondary)
                        Text(
                            "${stats.finishedThisYear} / $yearlyBookGoal",
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            color = RelayColors.TextPrimary
                        )
                        RelayProgressBar(
                            progress = (stats.finishedThisYear.toFloat() / yearlyBookGoal.coerceAtLeast(1)).coerceIn(0f, 1f),
                            color = RelayColors.Emerald,
                            height = 6.dp
                        )
                    }
                }
            }

            if (editingGoals) {
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Daily minutes", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 30, 45, 60, 90).forEach { m ->
                                RelayPillChip(
                                    label = "${m}m",
                                    selected = dailyMinutesGoal == m,
                                    onClick = { onUpdateGoals(yearlyBookGoal, m) },
                                    unselectedContainer = RelayColors.SurfaceHigh
                                )
                            }
                        }
                        Text("Books per year", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(6, 12, 24, 36, 52).forEach { b ->
                                RelayPillChip(
                                    label = "$b books",
                                    selected = yearlyBookGoal == b,
                                    onClick = { onUpdateGoals(b, dailyMinutesGoal) },
                                    unselectedContainer = RelayColors.SurfaceHigh
                                )
                            }
                        }
                    }
                }
            }

            // 14-day listening bar chart (flat Canvas, zero borders/gridlines)
            Surface(
                color = RelayColors.SurfaceCard,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Last 14 days", style = MaterialTheme.typography.titleSmall, color = RelayColors.TextPrimary)
                    val bars = stats.dailyBars
                    val maxMin = maxOf(bars.maxOfOrNull { it.minutes } ?: 1, dailyMinutesGoal, 1)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                    ) {
                        if (bars.isEmpty()) return@Canvas
                        val gap = 6.dp.toPx()
                        val barW = ((size.width - gap * (bars.size - 1)) / bars.size).coerceAtLeast(4f)
                        bars.forEachIndexed { idx, bar ->
                            val frac = (bar.minutes.toFloat() / maxMin.toFloat()).coerceIn(0f, 1f)
                            val h = (size.height * frac).coerceAtLeast(if (bar.minutes > 0) 6.dp.toPx() else 3.dp.toPx())
                            val x = idx * (barW + gap)
                            val y = size.height - h
                            drawRoundRect(
                                color = when {
                                    bar.isToday -> Color(0xFFE0C07F)
                                    bar.minutes > 0 -> Color(0x99D4AF6A)
                                    else -> Color(0xFF24242D)
                                },
                                topLeft = Offset(x, y),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        bars.forEach { bar ->
                            Text(
                                text = bar.dayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (bar.isToday) RelayColors.AmberBright else RelayColors.TextTertiary
                            )
                        }
                    }
                }
            }

            if (stats.topAuthors.isNotEmpty() || stats.topGenres.isNotEmpty()) {
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (stats.topAuthors.isNotEmpty()) {
                            Text("Top authors", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                stats.topAuthors.forEach { (name, min) ->
                                    RelayBadgePill(text = "$name · ${min}m", containerColor = RelayColors.SurfaceHigh)
                                }
                            }
                        }
                        if (stats.topGenres.isNotEmpty()) {
                            Text("Top genres", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                stats.topGenres.forEach { (name, min) ->
                                    RelayBadgePill(text = "$name · ${min}m", containerColor = RelayColors.SurfaceHigh)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// 6. Create / Pick Collection Sheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddToCollectionSheet(
    bookTitle: String,
    collections: List<CollectionEntity>,
    onPickCollection: (String) -> Unit,
    onCreateCollection: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Add to Collection", style = MaterialTheme.typography.headlineSmall, color = RelayColors.TextPrimary)
            Text(bookTitle, style = MaterialTheme.typography.bodySmall, color = RelayColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RelayTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = "New collection name",
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    enabled = newName.isNotBlank(),
                    onClick = { onCreateCollection(newName); newName = "" },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.Amber,
                        contentColor = RelayColors.OnAmber
                    ),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Create")
                }
            }

            collections.forEach { col ->
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(14.dp),
                    onClick = { onPickCollection(col.id); onDismiss() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(col.name, style = MaterialTheme.typography.titleSmall, color = RelayColors.TextPrimary)
                        Icon(Icons.Filled.Add, contentDescription = null, tint = RelayColors.Amber)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// 7. Book Actions Sheet (Queue, Edit Metadata, Chapters, Collections, Delete)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookActionsSheet(
    book: AudiobookEntity,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onEditMetadata: () -> Unit,
    onEditChapters: () -> Unit,
    onAddToCollection: () -> Unit,
    onMoveShelf: (String) -> Unit,
    onFindMagnet: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                CoverImage(
                    url = book.coverUrl,
                    contentDescription = book.title,
                    cornerRadius = 10.dp,
                    showBorder = false,
                    modifier = Modifier.size(width = 48.dp, height = 68.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = buildList {
                        if (book.author.isNotBlank()) add(book.author)
                        if (!book.seriesName.isNullOrBlank()) {
                            add(book.seriesName + (book.seriesIndex?.let { " #${it.toString().removeSuffix(".0")}" } ?: ""))
                        }
                    }.joinToString(" · ")
                    if (sub.isNotBlank()) {
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = RelayColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (book.hasPlayableAudio) {
                SheetActionRow(Icons.Filled.PlayArrow, "Play now") { onDismiss(); onPlay() }
                SheetActionRow(Icons.AutoMirrored.Filled.QueueMusic, "Play next in queue") { onDismiss(); onPlayNext() }
                SheetActionRow(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to Up Next") { onDismiss(); onAddToQueue() }
                SheetActionRow(Icons.Filled.History, "Chapters & Audnexus lookup") { onDismiss(); onEditChapters() }
            } else {
                SheetActionRow(Icons.Filled.Search, "Find magnet") { onDismiss(); onFindMagnet() }
            }
            SheetActionRow(Icons.Filled.Edit, "Edit details & cover") { onDismiss(); onEditMetadata() }
            SheetActionRow(Icons.Filled.Add, "Add to collection") { onDismiss(); onAddToCollection() }
            SheetActionRow(
                icon = Icons.Filled.Check,
                label = if (book.shelf == AudiobookEntity.SHELF_FINISHED) "Move to In progress" else "Mark as Finished"
            ) {
                onDismiss()
                onMoveShelf(if (book.shelf == AudiobookEntity.SHELF_FINISHED) AudiobookEntity.SHELF_NOW_PLAYING else AudiobookEntity.SHELF_FINISHED)
            }
            SheetActionRow(Icons.Filled.Delete, "Delete book", tint = RelayColors.Coral) { onDismiss(); onDelete() }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = RelayColors.TextPrimary,
    onClick: () -> Unit
) {
    Surface(
        color = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(14.dp),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = tint)
        }
    }
}
