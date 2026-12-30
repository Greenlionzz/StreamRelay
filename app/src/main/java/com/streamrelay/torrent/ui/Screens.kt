package com.streamrelay.torrent.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonChecked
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamrelay.torrent.core.discover.CoverMatchResult
import com.streamrelay.torrent.core.discover.DiscoverBook
import com.streamrelay.torrent.core.discover.TorrentTitleParser
import com.streamrelay.torrent.core.localfile.LocalAudioFileMeta
import com.streamrelay.torrent.core.localfile.LocalAudioMetadataReader
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.pipeline.PipelineProgress
import com.streamrelay.torrent.core.seedr.SEEDR_FREE_LIMIT_BYTES
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.core.torrent.TorrentFileInfo
import com.streamrelay.torrent.core.torrent.TorrentFileTree
import com.streamrelay.torrent.core.torrent.TorrentPipelineStatus
import com.streamrelay.torrent.data.local.ChannelEntity
import com.streamrelay.torrent.data.local.TorrentTaskEntity
import com.streamrelay.torrent.ui.components.TorrentFileTreePicker
import com.streamrelay.torrent.ui.components.formatTorrentSize
import com.streamrelay.torrent.ui.discover.PendingTransferDraft
import com.streamrelay.torrent.ui.theme.CoverImage
import com.streamrelay.torrent.ui.theme.RelayBadgePill
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.RelayProgressBar
import com.streamrelay.torrent.ui.theme.RelayTextField
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.streamrelay.torrent.ui.theme.GlassBorder
import com.streamrelay.torrent.ui.theme.glassBackground
import androidx.compose.ui.graphics.Color
import com.streamrelay.torrent.ui.theme.RelayBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TelegramLoginScreen(
    state: MainUiState,
    hasUnseenCrash: Boolean,
    onOpenCrashLog: () -> Unit,
    snackbarHostState: SnackbarHostState,
    viewModel: MainViewModel
) {
    var apiId by remember(state.prefs.apiId) {
        mutableStateOf(if (state.prefs.apiId > 0) state.prefs.apiId.toString() else "")
    }
    var apiHash by remember(state.prefs.apiHash) { mutableStateOf(state.prefs.apiHash) }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Scaffold(
        modifier = Modifier.glassBackground(),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = RelayColors.TextPrimary)) { append("Stream") }
                            withStyle(SpanStyle(color = RelayColors.Amber)) { append("Relay") }
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    if (CrashLogger.isEnabled) {
                        FilledTonalIconButton(
                            onClick = onOpenCrashLog,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = RelayColors.SurfaceCard,
                                contentColor = RelayColors.TextSecondary
                            )
                        ) {
                            Icon(Icons.Filled.BugReport, contentDescription = "Crash & debug log")
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .padding(24.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (CrashLogger.isEnabled && hasUnseenCrash) {
                        CrashBannerCard(onClick = onOpenCrashLog)
                    }
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(RelayColors.AmberSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.RadioButtonChecked,
                            contentDescription = null,
                            tint = RelayColors.Amber,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "Connect Telegram",
                        style = MaterialTheme.typography.headlineSmall,
                        color = RelayColors.TextPrimary
                    )
                    Text(
                        text = "Sign in to stream sequential torrent chunks directly into your private Telegram channel and listen anywhere.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RelayColors.TextSecondary
                    )

                    when (val auth = state.authState) {
                        is TelegramAuthState.Uninitialized,
                        is TelegramAuthState.Error -> {
                            if (auth is TelegramAuthState.Error) {
                                Surface(
                                    color = RelayColors.CoralSoft,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = auth.message,
                                        color = RelayColors.Coral,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                            RelayTextField(
                                value = apiId,
                                onValueChange = { apiId = it },
                                placeholder = "Telegram API ID",
                                modifier = Modifier.fillMaxWidth()
                            )
                            RelayTextField(
                                value = apiHash,
                                onValueChange = { apiHash = it },
                                placeholder = "Telegram API Hash",
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.saveAndStartTelegram(apiId, apiHash) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RelayColors.Amber,
                                    contentColor = RelayColors.OnAmber
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Text("Continue")
                            }
                            Text(
                                text = "Get API credentials from my.telegram.org.",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.TextTertiary
                            )
                        }

                        is TelegramAuthState.WaitingForPhone -> {
                            RelayTextField(
                                value = phone,
                                onValueChange = { phone = it },
                                placeholder = "Phone number (+country code)",
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.submitPhone(phone) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RelayColors.Amber,
                                    contentColor = RelayColors.OnAmber
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Text("Send Code")
                            }
                        }

                        is TelegramAuthState.WaitingForCode -> {
                            RelayTextField(
                                value = code,
                                onValueChange = { code = it },
                                placeholder = "Login Code",
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.submitCode(code) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RelayColors.Amber,
                                    contentColor = RelayColors.OnAmber
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Text("Verify Code")
                            }
                        }

                        is TelegramAuthState.WaitingForPassword -> {
                            RelayTextField(
                                value = password,
                                onValueChange = { password = it },
                                placeholder = auth.hint?.let { "2FA Password ($it)" } ?: "2FA Password",
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.submitPassword(password) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RelayColors.Amber,
                                    contentColor = RelayColors.OnAmber
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Text("Sign In")
                            }
                        }

                        is TelegramAuthState.LoggingOut -> Text(
                            "Signing out…",
                            color = RelayColors.TextSecondary
                        )

                        is TelegramAuthState.Ready -> Unit
                    }
                }
            }
        }
    }
}

@Composable
internal fun TorrentTaskCard(
    task: TorrentTaskEntity,
    live: PipelineProgress?,
    coverUrl: String? = null,
    seedrConnected: Boolean = false,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSwitchToSeedr: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val status = live?.status ?: TorrentPipelineStatus.fromStored(task.status)
    val total = maxOf(task.totalSizeBytes, live?.totalSizeBytes ?: 0L)
    val downloaded = maxOf(task.downloadedBytes, live?.downloadedBytes ?: 0L)
    val uploaded = maxOf(task.uploadedBytes, live?.uploadedBytes ?: 0L)
    val isActiveTransfer = !status.isTerminal && status != TorrentPipelineStatus.PAUSED
    // Never show stale speed or peer counts when paused or finished.
    val dlSpeed = if (isActiveTransfer) live?.downloadSpeedBytesPerSec ?: 0L else 0L
    val ulSpeed = if (isActiveTransfer) live?.uploadSpeedBytesPerSec ?: 0L else 0L
    val peers = if (isActiveTransfer) live?.peers ?: 0 else 0

    val dlFraction = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val ulFraction = if (total > 0L) (uploaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val isCompleted = status == TorrentPipelineStatus.COMPLETED
    val dlTrackColor = if (isCompleted) RelayColors.Emerald.copy(alpha = 0.72f) else RelayColors.Amber
    val ulTrackColor = if (isCompleted) RelayColors.Emerald.copy(alpha = 0.72f) else RelayColors.Cyan
    val statusLabel = when {
        task.engineType == TorrentTaskEntity.ENGINE_LOCAL &&
            (status == TorrentPipelineStatus.STREAMING || status == TorrentPipelineStatus.BUFFERING || status == TorrentPipelineStatus.FETCHING_METADATA) ->
            "Uploading"
        status == TorrentPipelineStatus.BUFFERING -> "Buffering to ${task.thresholdPercent}%"
        else -> status.label
    }
    val (pillBg, pillFg) = when (status) {
        TorrentPipelineStatus.COMPLETED -> RelayColors.EmeraldSoft to RelayColors.Emerald
        TorrentPipelineStatus.FAILED, TorrentPipelineStatus.CANCELLED -> RelayColors.CoralSoft to RelayColors.Coral
        TorrentPipelineStatus.PAUSED -> RelayColors.SurfaceHighest to RelayColors.TextSecondary
        TorrentPipelineStatus.STREAMING -> RelayColors.CyanSoft to RelayColors.Cyan
        else -> RelayColors.AmberSoft to RelayColors.Amber
    }

    Surface(
        color = RelayColors.SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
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
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!coverUrl.isNullOrBlank()) {
                    CoverImage(
                        url = coverUrl,
                        contentDescription = task.name,
                        cornerRadius = 8.dp,
                        iconSize = 20.dp,
                        showBorder = false,
                        modifier = Modifier.size(width = 44.dp, height = 56.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = live?.name?.ifBlank { task.name } ?: task.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = RelayColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RelayBadgePill(
                            text = statusLabel,
                            containerColor = pillBg,
                            contentColor = pillFg
                        )
                        if (task.engineType == TorrentTaskEntity.ENGINE_SEEDR) {
                            RelayBadgePill(
                                text = "Seedr",
                                containerColor = RelayColors.CyanSoft,
                                contentColor = RelayColors.Cyan
                            )
                        } else if (task.engineType == TorrentTaskEntity.ENGINE_LOCAL) {
                            RelayBadgePill(
                                text = "Local",
                                containerColor = RelayColors.AmberSoft,
                                contentColor = RelayColors.AmberBright
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (status.isTerminal) {
                        if (status == TorrentPipelineStatus.FAILED) {
                            FilledTonalIconButton(
                                onClick = onResume,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = RelayColors.Amber,
                                    contentColor = RelayColors.OnAmber
                                ),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Retry", modifier = Modifier.size(20.dp))
                            }
                        }
                        FilledTonalIconButton(
                            onClick = onDelete,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = RelayColors.SurfaceHigh,
                                contentColor = RelayColors.TextSecondary
                            ),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove", modifier = Modifier.size(18.dp))
                        }
                    } else {
                        if (status == TorrentPipelineStatus.PAUSED) {
                            FilledTonalIconButton(
                                onClick = onResume,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = RelayColors.Amber,
                                    contentColor = RelayColors.OnAmber
                                ),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Resume", modifier = Modifier.size(20.dp))
                            }
                        } else {
                            FilledTonalIconButton(
                                onClick = onPause,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = RelayColors.SurfaceHigh,
                                    contentColor = RelayColors.TextPrimary
                                ),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Filled.Pause, contentDescription = "Pause", modifier = Modifier.size(20.dp))
                            }
                        }
                        IconButton(onClick = onCancel, modifier = Modifier.size(44.dp)) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Cancel",
                                tint = RelayColors.TextTertiary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (task.engineType != TorrentTaskEntity.ENGINE_LOCAL) {
                // Torrent Download track
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Torrent Download",
                            style = MaterialTheme.typography.labelSmall,
                            color = RelayColors.TextSecondary
                        )
                        val speedText = if (dlSpeed > 0) " · ${ByteFormat.speed(dlSpeed)}" else ""
                        val peerText = if (peers > 0) " · $peers peers" else ""
                        Text(
                            text = "${(dlFraction * 100).toInt()}%$speedText$peerText",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = if (isCompleted) RelayColors.TextSecondary else RelayColors.Amber
                        )
                    }
                    RelayProgressBar(
                        progress = dlFraction,
                        color = dlTrackColor,
                        height = 6.dp
                    )
                    val contiguous = maxOf(task.contiguousBytes, live?.contiguousBytes ?: 0L)
                    val dlSubText = if (!status.isTerminal && contiguous < downloaded) {
                        "${ByteFormat.bytes(downloaded)} / ${ByteFormat.bytes(total)} · contiguous ${ByteFormat.bytes(contiguous)}"
                    } else {
                        "${ByteFormat.bytes(downloaded)} / ${ByteFormat.bytes(total)}"
                    }
                    Text(
                        text = dlSubText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = RelayColors.TextTertiary
                    )
                }
            }

            // Telegram Upload track
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Telegram Upload",
                        style = MaterialTheme.typography.labelSmall,
                        color = RelayColors.TextSecondary
                    )
                    val speedText = if (ulSpeed > 0) " · ${ByteFormat.speed(ulSpeed)}" else ""
                    Text(
                        text = "${(ulFraction * 100).toInt()}%$speedText",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (isCompleted) RelayColors.TextSecondary else RelayColors.Cyan
                    )
                }
                RelayProgressBar(
                    progress = ulFraction,
                    color = ulTrackColor,
                    height = 6.dp
                )
                val triggerText = if (
                    task.engineType != TorrentTaskEntity.ENGINE_LOCAL &&
                    uploaded == 0L && total > 0L && !status.isTerminal
                ) {
                    val byPct = (total * task.thresholdPercent.toLong()) / 100L
                    val trigger = minOf(byPct, task.chunkSizeBytes).coerceAtLeast(1L)
                    " · starts at ${ByteFormat.bytes(trigger)}"
                } else if (task.engineType == TorrentTaskEntity.ENGINE_LOCAL) {
                    " · from device storage"
                } else {
                    ""
                }
                Text(
                    text = "${ByteFormat.bytes(uploaded)} / ${ByteFormat.bytes(total)}$triggerText",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = RelayColors.TextTertiary
                )
            }

            task.errorMessage?.takeIf { it.isNotBlank() }?.let {
                Surface(
                    color = RelayColors.CoralSoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = it,
                        color = RelayColors.Coral,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            val canSwitchToSeedr = seedrConnected &&
                task.engineType != TorrentTaskEntity.ENGINE_SEEDR &&
                task.engineType != TorrentTaskEntity.ENGINE_LOCAL &&
                (total <= 0L || total <= SEEDR_FREE_LIMIT_BYTES) &&
                (status == TorrentPipelineStatus.PAUSED ||
                    status == TorrentPipelineStatus.FAILED ||
                    (status == TorrentPipelineStatus.FETCHING_METADATA && peers == 0) ||
                    (status == TorrentPipelineStatus.STREAMING && peers == 0 && dlSpeed == 0L))
            if (canSwitchToSeedr) {
                FilledTonalButton(
                    onClick = onSwitchToSeedr,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.CyanSoft,
                        contentColor = RelayColors.Cyan
                    ),
                    modifier = Modifier.fillMaxWidth().height(38.dp)
                ) {
                    Text("Slow or stuck? Switch to Seedr Cloud (≤ 2 GB)", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddTorrentDialog(
    initialSourceUri: String,
    initialIsTorrentFile: Boolean,
    initialDraft: PendingTransferDraft? = null,
    channels: List<ChannelEntity>,
    defaultChatId: Long?,
    defaultThreshold: Int,
    defaultChunkMb: Int,
    defaultDeleteChunks: Boolean,
    seedrConnected: Boolean = false,
    onRefreshChannels: () -> Unit,
    onCreateChannel: (String) -> Unit,
    onPickTorrentUri: suspend (Uri) -> String?,
    onExtractTorrentName: suspend (String, Boolean) -> String? = { _, _ -> null },
    onLookupBookCovers: suspend (String, String) -> CoverMatchResult = { _, _ -> CoverMatchResult(emptyList()) },
    onInspectTorrentFiles: suspend (String, Boolean) -> Result<List<TorrentFileInfo>> = { _, _ -> Result.success(emptyList()) },
    onInspectLocalFiles: suspend (List<Uri>) -> List<LocalAudioFileMeta> = { emptyList() },
    onConfirmLocalFiles: (List<LocalAudioFileMeta>, Long, Int, Boolean, PendingTransferDraft?, Int?) -> Unit = { _, _, _, _, _, _ -> },
    onDismiss: () -> Unit,
    onConfirm: (String, Boolean, Long, Int, Int, Boolean, PendingTransferDraft?, String, Set<Int>, Set<String>) -> Unit
) {
    val context = LocalContext.current
    var sourceUri by remember(initialSourceUri) { mutableStateOf(initialSourceUri) }
    var isTorrentFile by remember(initialIsTorrentFile) { mutableStateOf(initialIsTorrentFile) }
    var isLocalMode by remember { mutableStateOf(false) }
    var localFiles by remember { mutableStateOf<List<LocalAudioFileMeta>>(emptyList()) }
    var localReleaseYear by remember { mutableStateOf<Int?>(null) }
    var isInspectingLocal by remember { mutableStateOf(false) }
    var selectedEngine by remember { mutableStateOf(TorrentTaskEntity.ENGINE_TORRENT) }
    var parsedFileLabel by remember(initialSourceUri, initialIsTorrentFile) {
        mutableStateOf<String?>(null)
    }

    var inspectedFiles by remember { mutableStateOf<List<TorrentFileInfo>>(emptyList()) }
    var inspectedForSource by remember { mutableStateOf("") }
    var selectedFileIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var isInspectingFiles by remember { mutableStateOf(false) }
    var inspectError by remember { mutableStateOf<String?>(null) }

    val totalTorrentSizeBytes = remember(inspectedFiles) { inspectedFiles.sumOf { it.sizeBytes } }
    val selectedTorrentSizeBytes = remember(inspectedFiles, selectedFileIndices) {
        TorrentFileTree.selectedSizeBytes(inspectedFiles, selectedFileIndices)
    }
    val exceedsSeedrLimit = totalTorrentSizeBytes > SEEDR_FREE_LIMIT_BYTES
    val hasFolderStructure = remember(inspectedFiles) { TorrentFileTree.hasFolders(inspectedFiles) }

    var bookTitle by remember(initialDraft) { mutableStateOf(initialDraft?.title.orEmpty()) }
    var bookAuthor by remember(initialDraft) { mutableStateOf(initialDraft?.author.orEmpty()) }
    var bookCoverUrl by remember(initialDraft) { mutableStateOf(initialDraft?.coverUrl) }
    var bookSummary by remember(initialDraft) { mutableStateOf(initialDraft?.summary) }
    var bookGenre by remember(initialDraft) { mutableStateOf(initialDraft?.genre) }
    var userEditedBook by remember(initialDraft) { mutableStateOf(initialDraft != null) }

    var coverMatches by remember(initialDraft) { mutableStateOf<List<DiscoverBook>>(emptyList()) }
    var coverSourceLabel by remember(initialDraft) { mutableStateOf<String?>(null) }
    var isFetchingCover by remember(initialDraft) { mutableStateOf(false) }
    var coverStatusText by remember(initialDraft) { mutableStateOf<String?>(null) }
    var manualLookupNonce by remember { mutableIntStateOf(0) }
    var lastAutoLookupSource by remember(initialDraft) {
        mutableStateOf(if (initialDraft != null) initialSourceUri else "")
    }

    var selectedChatId by remember(defaultChatId, channels) {
        mutableStateOf(defaultChatId ?: channels.firstOrNull()?.chatId)
    }
    var newChannelTitle by remember { mutableStateOf("") }
    var threshold by remember { mutableFloatStateOf(defaultThreshold.toFloat()) }
    var chunkMb by remember { mutableFloatStateOf(defaultChunkMb.toFloat()) }
    var deleteChunks by remember { mutableStateOf(defaultDeleteChunks) }
    val scope = rememberCoroutineScope()

    fun applyInspectedFiles(sourceKey: String, files: List<TorrentFileInfo>) {
        inspectedFiles = files
        inspectedForSource = sourceKey
        val audio = TorrentFileTree.audioIndices(files)
        selectedFileIndices = if (audio.isNotEmpty() && audio.size < files.size) {
            audio
        } else {
            files.map { it.index }.toSet()
        }
        inspectError = null
        if (files.sumOf { it.sizeBytes } > SEEDR_FREE_LIMIT_BYTES &&
            selectedEngine == TorrentTaskEntity.ENGINE_SEEDR
        ) {
            selectedEngine = TorrentTaskEntity.ENGINE_TORRENT
        }
    }

    fun inspectCurrentSource() {
        val cleaned = sourceUri.trim()
        if (cleaned.isBlank() || isInspectingFiles) return
        scope.launch {
            isInspectingFiles = true
            inspectError = null
            val res = onInspectTorrentFiles(cleaned, isTorrentFile)
            isInspectingFiles = false
            res.onSuccess { files ->
                if (files.isEmpty()) {
                    inspectError = "No files found in this torrent."
                } else {
                    applyInspectedFiles(cleaned, files)
                }
            }.onFailure { err ->
                inspectError = err.message ?: "Could not load torrent file list."
            }
        }
    }

    // Reset inspection when source changes; auto-inspect .torrent files immediately.
    LaunchedEffect(sourceUri, isTorrentFile, isLocalMode) {
        if (isLocalMode) return@LaunchedEffect
        val cleaned = sourceUri.trim()
        if (cleaned != inspectedForSource) {
            inspectedFiles = emptyList()
            selectedFileIndices = emptySet()
            inspectError = null
        }
        if (isTorrentFile && cleaned.isNotBlank() && cleaned != inspectedForSource) {
            isInspectingFiles = true
            val res = onInspectTorrentFiles(cleaned, true)
            isInspectingFiles = false
            res.onSuccess { files ->
                if (files.isNotEmpty()) applyInspectedFiles(cleaned, files)
            }.onFailure { err ->
                inspectError = err.message ?: "Could not read .torrent file contents."
            }
        }
    }

    fun applyBookMatch(match: DiscoverBook) {
        bookTitle = match.title
        if (match.author.isNotBlank()) bookAuthor = match.author
        bookCoverUrl = match.coverUrl
        bookSummary = match.summary
        bookGenre = match.genre
        userEditedBook = false
    }

    fun clearCoverSelection() {
        bookCoverUrl = null
        bookSummary = null
        bookGenre = null
        coverStatusText = "Cover removed"
    }

    // Automatically parse title/author & fetch cover when a magnet link (with dn=) or .torrent file is supplied.
    LaunchedEffect(sourceUri, isTorrentFile, isLocalMode) {
        if (isLocalMode) return@LaunchedEffect
        val trimmed = sourceUri.trim()
        if (trimmed.isBlank()) {
            parsedFileLabel = null
            if (initialDraft == null) coverStatusText = null
            return@LaunchedEffect
        }
        val looksLikeSource = if (isTorrentFile) {
            true
        } else {
            trimmed.startsWith("magnet:?", ignoreCase = true)
        }
        if (!looksLikeSource || trimmed == lastAutoLookupSource) return@LaunchedEffect

        delay(500L)
        val rawName = onExtractTorrentName(trimmed, isTorrentFile)
        if (isTorrentFile) {
            parsedFileLabel = rawName
        }
        if (rawName.isNullOrBlank()) {
            if (!isTorrentFile) {
                coverStatusText = "No title in magnet — enter title to fetch cover or it will auto-fetch after metadata loads"
            }
            return@LaunchedEffect
        }

        lastAutoLookupSource = trimmed
        val parsed = TorrentTitleParser.parseBookQuery(rawName)
        if (!userEditedBook || bookTitle.isBlank()) {
            bookTitle = parsed.title.ifBlank { rawName }
            bookAuthor = parsed.author
            bookCoverUrl = null
            bookSummary = null
            bookGenre = null
        }

        isFetchingCover = true
        coverStatusText = "Fetching book cover…"
        val result = runCatching {
            onLookupBookCovers(parsed.title.ifBlank { rawName }, parsed.author)
        }.getOrDefault(CoverMatchResult(emptyList()))
        isFetchingCover = false
        coverMatches = result.matches
        coverSourceLabel = result.sourceLabel
        val best = result.matches.firstOrNull()
        if (best != null) {
            applyBookMatch(best)
            coverStatusText = result.sourceLabel?.let { "Matched via $it" } ?: "Cover matched"
        } else {
            coverStatusText = "No cover match — edit title & tap Fetch"
        }
    }

    // Manual cover lookup when user edits title/author and taps Fetch Cover.
    LaunchedEffect(manualLookupNonce) {
        if (manualLookupNonce == 0) return@LaunchedEffect
        val q = bookTitle.trim()
        if (q.isBlank()) {
            coverStatusText = "Enter a book title first"
            return@LaunchedEffect
        }
        isFetchingCover = true
        coverStatusText = "Searching covers…"
        val result = runCatching {
            onLookupBookCovers(q, bookAuthor.trim())
        }.getOrDefault(CoverMatchResult(emptyList()))
        isFetchingCover = false
        coverMatches = result.matches
        coverSourceLabel = result.sourceLabel
        val best = result.matches.firstOrNull()
        if (best != null) {
            applyBookMatch(best)
            coverStatusText = result.sourceLabel?.let { "Matched via $it" } ?: "Cover matched"
        } else {
            coverStatusText = "No cover found for \"$q\""
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val path = onPickTorrentUri(uri)
                if (path != null) {
                    isLocalMode = false
                    isTorrentFile = true
                    userEditedBook = false
                    lastAutoLookupSource = ""
                    sourceUri = path
                }
            }
        }
    }

    val localAudioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isLocalMode = true
                isInspectingLocal = true
                coverStatusText = "Reading audio tags…"
                val inspected = onInspectLocalFiles(uris)
                isInspectingLocal = false
                if (inspected.isEmpty()) {
                    coverStatusText = "Could not read selected file(s)"
                    return@launch
                }
                localFiles = inspected
                val derived = LocalAudioMetadataReader.deriveBookQuery(inspected)
                bookTitle = derived.title
                bookAuthor = derived.author
                bookGenre = derived.genre
                localReleaseYear = derived.releaseYear
                bookCoverUrl = null
                bookSummary = null
                coverMatches = emptyList()
                userEditedBook = false

                if (derived.title.isNotBlank()) {
                    isFetchingCover = true
                    coverStatusText = "Fetching book cover & details…"
                    val result = runCatching {
                        onLookupBookCovers(derived.title, derived.author)
                    }.getOrDefault(CoverMatchResult(emptyList()))
                    isFetchingCover = false
                    coverMatches = result.matches
                    coverSourceLabel = result.sourceLabel
                    val best = result.matches.firstOrNull()
                    if (best != null) {
                        applyBookMatch(best)
                        coverStatusText = result.sourceLabel?.let { "Matched via $it" } ?: "Cover matched"
                    } else {
                        coverStatusText = "No cover match — edit title & tap Search"
                    }
                } else {
                    coverStatusText = "Enter a book title & tap Search to fetch cover"
                }
            }
        }
    }

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (isLocalMode) "Upload Local Audiobook" else "Add Book",
                style = MaterialTheme.typography.headlineSmall,
                color = RelayColors.TextPrimary
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RelayPillChip(
                    label = "Magnet Link",
                    selected = !isLocalMode && !isTorrentFile,
                    onClick = {
                        isLocalMode = false
                        isTorrentFile = false
                    }
                )
                RelayPillChip(
                    label = ".torrent File",
                    selected = !isLocalMode && isTorrentFile,
                    onClick = {
                        isLocalMode = false
                        isTorrentFile = true
                    }
                )
                RelayPillChip(
                    label = "Local File",
                    selected = isLocalMode,
                    onClick = {
                        isLocalMode = true
                    }
                )
            }

            if (isLocalMode) {
                FilledTonalButton(
                    onClick = { localAudioPicker.launch(arrayOf("audio/*", "*/*")) },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.SurfaceHigh,
                        contentColor = RelayColors.TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isInspectingLocal) {
                        CircularProgressIndicator(
                            color = RelayColors.Amber,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Reading audio files…")
                    } else {
                        Icon(Icons.Filled.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (localFiles.isNotEmpty()) "Change audio file(s)" else "Pick audio file(s) (.m4b, .mp3, …)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (localFiles.isNotEmpty()) {
                    val totalBytes = remember(localFiles) { localFiles.sumOf { it.sizeBytes } }
                    Surface(
                        color = RelayColors.SurfaceCard,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${localFiles.size} ${if (localFiles.size == 1) "file" else "files"} selected · ${formatTorrentSize(totalBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = RelayColors.AmberBright
                            )
                            localFiles.take(5).forEach { meta ->
                                Text(
                                    text = "${meta.displayName} (${formatTorrentSize(meta.sizeBytes)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RelayColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (localFiles.size > 5) {
                                Text(
                                    text = "+${localFiles.size - 5} more file(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RelayColors.TextTertiary
                                )
                            }
                        }
                    }
                }
            } else if (isTorrentFile) {
                FilledTonalButton(
                    onClick = { filePicker.launch(arrayOf("application/x-bittorrent", "*/*")) },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.SurfaceHigh,
                        contentColor = RelayColors.TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (sourceUri.isNotBlank()) "Change .torrent file" else "Pick .torrent file",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (sourceUri.isNotBlank()) {
                    Text(
                        text = parsedFileLabel ?: sourceUri.substringAfterLast('/'),
                        style = MaterialTheme.typography.labelSmall,
                        color = RelayColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            } else {
                RelayTextField(
                    value = sourceUri,
                    onValueChange = { sourceUri = it },
                    placeholder = "magnet:?xt=urn:btih:…",
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                if (!clip.isNullOrBlank()) {
                                    isLocalMode = false
                                    isTorrentFile = false
                                    userEditedBook = false
                                    lastAutoLookupSource = ""
                                    sourceUri = clip
                                }
                            }
                        ) {
                            Icon(
                                Icons.Filled.ContentPaste,
                                contentDescription = "Paste magnet link",
                                tint = RelayColors.Amber,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Book Cover & Metadata Card
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Book Cover & Details", style = MaterialTheme.typography.titleSmall)
                        if (!bookCoverUrl.isNullOrBlank()) {
                            TextButton(
                                onClick = { clearCoverSelection() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Clear", color = RelayColors.TextTertiary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 64.dp, height = 92.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(RelayColors.SurfaceHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            CoverImage(
                                url = bookCoverUrl,
                                contentDescription = bookTitle.ifBlank { "Book cover" },
                                cornerRadius = 10.dp,
                                iconSize = 24.dp,
                                showBorder = false,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isFetchingCover) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(RelayColors.Obsidian.copy(alpha = 0.55f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = RelayColors.Amber,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RelayTextField(
                                value = bookTitle,
                                onValueChange = {
                                    bookTitle = it
                                    userEditedBook = true
                                },
                                placeholder = "Book title (auto-detected)",
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RelayTextField(
                                    value = bookAuthor,
                                    onValueChange = {
                                        bookAuthor = it
                                        userEditedBook = true
                                    },
                                    placeholder = "Author (optional)",
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalIconButton(
                                    enabled = bookTitle.isNotBlank() && !isFetchingCover,
                                    onClick = { manualLookupNonce++ },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = RelayColors.AmberSoft,
                                        contentColor = RelayColors.AmberBright
                                    ),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Search,
                                        contentDescription = "Fetch book cover",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    coverStatusText?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status.startsWith("Matched")) RelayColors.Emerald else RelayColors.TextTertiary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (coverMatches.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Other matches${coverSourceLabel?.let { " · $it" } ?: ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.TextSecondary
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                coverMatches.forEach { candidate ->
                                    val isSelected = candidate.coverUrl != null && candidate.coverUrl == bookCoverUrl
                                    Box(
                                        modifier = Modifier
                                            .size(width = 48.dp, height = 68.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSelected) RelayColors.AmberSoft else RelayColors.SurfaceHigh)
                                            .clickable {
                                                applyBookMatch(candidate)
                                                coverStatusText = coverSourceLabel?.let { "Matched via $it" } ?: "Cover selected"
                                            }
                                            .padding(if (isSelected) 2.dp else 0.dp)
                                    ) {
                                        CoverImage(
                                            url = candidate.coverUrl,
                                            contentDescription = candidate.title,
                                            cornerRadius = 6.dp,
                                            iconSize = 16.dp,
                                            showBorder = false,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        if (isSelected) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(3.dp)
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .background(RelayColors.Amber),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    contentDescription = "Selected cover",
                                                    tint = RelayColors.OnAmber,
                                                    modifier = Modifier.size(11.dp)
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

            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Private Channel", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = onRefreshChannels) {
                            Text("Refresh", color = RelayColors.Amber)
                        }
                    }

                    if (channels.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            channels.forEach { channel ->
                                RelayPillChip(
                                    label = channel.title,
                                    selected = selectedChatId == channel.chatId,
                                    onClick = { selectedChatId = channel.chatId },
                                    unselectedContainer = RelayColors.SurfaceHigh
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RelayTextField(
                            value = newChannelTitle,
                            onValueChange = { newChannelTitle = it },
                            placeholder = "New channel name",
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            enabled = newChannelTitle.isNotBlank(),
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = RelayColors.SurfaceHighest,
                                contentColor = RelayColors.TextPrimary
                            ),
                            onClick = {
                                onCreateChannel(newChannelTitle)
                                newChannelTitle = ""
                            }
                        ) {
                            Text("Create")
                        }
                    }
                }
            }

            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isLocalMode) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Start upload threshold", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "${threshold.roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = RelayColors.Amber
                                )
                            }
                            Slider(
                                value = threshold,
                                onValueChange = { threshold = it },
                                valueRange = 1f..50f,
                                colors = SliderDefaults.colors(
                                    thumbColor = RelayColors.Amber,
                                    activeTrackColor = RelayColors.Amber,
                                    inactiveTrackColor = RelayColors.SurfaceHighest
                                )
                            )
                        }
                    }
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Chunk size", style = MaterialTheme.typography.labelMedium)
                            Text(
                                "${chunkMb.roundToInt()} MB",
                                style = MaterialTheme.typography.labelMedium,
                                color = RelayColors.Cyan
                            )
                        }
                        Slider(
                            value = chunkMb,
                            onValueChange = { chunkMb = it },
                            valueRange = 10f..500f,
                            colors = SliderDefaults.colors(
                                thumbColor = RelayColors.Cyan,
                                activeTrackColor = RelayColors.Cyan,
                                inactiveTrackColor = RelayColors.SurfaceHighest
                            )
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isLocalMode) {
                                "Clean up staged copy after upload (original stays safe)"
                            } else {
                                "Clean up downloaded files after upload"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = RelayColors.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = deleteChunks,
                            onCheckedChange = { deleteChunks = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = RelayColors.OnAmber,
                                checkedTrackColor = RelayColors.Amber
                            )
                        )
                    }
                }
            }

            if (!isLocalMode) {
                // Folders & Files selector card (auto-loaded for .torrent; on-demand for magnet links)
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Folders & Files",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = RelayColors.TextPrimary
                                )
                                Text(
                                    text = when {
                                        isInspectingFiles -> "Reading torrent structure…"
                                        inspectedFiles.isNotEmpty() && hasFolderStructure ->
                                            "Expand folders to pick specific subfolders or files."
                                        inspectedFiles.isNotEmpty() ->
                                            "Select which files to download and upload."
                                        isTorrentFile -> "Pick a .torrent file to browse its folders."
                                        else -> "Optional: fetch metadata first to choose specific folders."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RelayColors.TextTertiary
                                )
                            }
                            if (isInspectingFiles) {
                                CircularProgressIndicator(
                                    color = RelayColors.Amber,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else if (sourceUri.isNotBlank()) {
                                TextButton(
                                    onClick = { inspectCurrentSource() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (inspectedFiles.isEmpty()) "Browse" else "Refresh",
                                        color = RelayColors.Amber,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }

                        inspectError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.Coral
                            )
                        }

                        if (inspectedFiles.isNotEmpty()) {
                            TorrentFileTreePicker(
                                files = inspectedFiles,
                                selectedIndices = selectedFileIndices,
                                onSelectionChange = { selectedFileIndices = it }
                            )
                        } else if (!isTorrentFile && sourceUri.isNotBlank() && !isInspectingFiles) {
                            FilledTonalButton(
                                onClick = { inspectCurrentSource() },
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = RelayColors.SurfaceHigh,
                                    contentColor = RelayColors.TextPrimary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Browse Folders & Files")
                            }
                        }
                    }
                }

                // Download Engine selector (Direct P2P always default)
                Surface(
                    color = RelayColors.SurfaceCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Download Engine",
                            style = MaterialTheme.typography.titleSmall,
                            color = RelayColors.TextPrimary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            RelayPillChip(
                                label = "Direct P2P",
                                selected = selectedEngine == TorrentTaskEntity.ENGINE_TORRENT,
                                onClick = { selectedEngine = TorrentTaskEntity.ENGINE_TORRENT }
                            )
                            RelayPillChip(
                                label = if (exceedsSeedrLimit) "Seedr (> 2 GB)" else "Seedr (≤ 2 GB)",
                                selected = selectedEngine == TorrentTaskEntity.ENGINE_SEEDR,
                                onClick = {
                                    if (seedrConnected && !exceedsSeedrLimit) {
                                        selectedEngine = TorrentTaskEntity.ENGINE_SEEDR
                                    }
                                },
                                unselectedContent = if (!seedrConnected || exceedsSeedrLimit) {
                                    RelayColors.TextTertiary
                                } else {
                                    RelayColors.TextSecondary
                                }
                            )
                        }
                        Text(
                            text = when {
                                !seedrConnected ->
                                    "Connect a free Seedr account in Settings to use cloud fetching for slow torrents (≤ 2 GB)."
                                exceedsSeedrLimit ->
                                    "Full torrent is ${formatTorrentSize(totalTorrentSizeBytes)}. Seedr free tier checks the full torrent size before filtering (selected: ${formatTorrentSize(selectedTorrentSizeBytes)}) — use Direct P2P to download only selected folders."
                                selectedEngine == TorrentTaskEntity.ENGINE_SEEDR && inspectedFiles.isNotEmpty() && selectedFileIndices.size < inspectedFiles.size ->
                                    "Seedr fetches the full ${formatTorrentSize(totalTorrentSizeBytes)} torrent in cloud, then streams only your selected ${selectedFileIndices.size} files (${formatTorrentSize(selectedTorrentSizeBytes)}) to Telegram and deletes the Seedr copy."
                                selectedEngine == TorrentTaskEntity.ENGINE_SEEDR ->
                                    "Fetches on Seedr cloud servers first, streams to Telegram, then frees your 2 GB slot."
                                else ->
                                    "Direct peer-to-peer sequential download (default, no size limit, skips unselected folders)."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (exceedsSeedrLimit && seedrConnected) RelayColors.Amber else RelayColors.TextTertiary
                        )
                    }
                }
            }

            val hasValidFileSelection = inspectedFiles.isEmpty() || selectedFileIndices.isNotEmpty()
            val canConfirm = if (isLocalMode) {
                localFiles.isNotEmpty() && selectedChatId != null && !isInspectingLocal
            } else {
                sourceUri.isNotBlank() && selectedChatId != null && hasValidFileSelection
            }
            Button(
                enabled = canConfirm,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RelayColors.Amber,
                    contentColor = RelayColors.OnAmber
                ),
                onClick = {
                    val chatId = selectedChatId ?: return@Button
                    val cleanUri = sourceUri.trim()
                    val draftToSave = if (
                        bookTitle.isNotBlank() ||
                        bookAuthor.isNotBlank() ||
                        !bookCoverUrl.isNullOrBlank()
                    ) {
                        PendingTransferDraft(
                            magnetUri = if (isLocalMode) "" else cleanUri,
                            title = bookTitle.trim(),
                            author = bookAuthor.trim(),
                            coverUrl = bookCoverUrl?.takeIf { it.isNotBlank() },
                            summary = bookSummary?.takeIf { it.isNotBlank() },
                            genre = bookGenre?.takeIf { it.isNotBlank() }
                        )
                    } else {
                        initialDraft
                    }
                    if (isLocalMode) {
                        onConfirmLocalFiles(
                            localFiles,
                            chatId,
                            chunkMb.roundToInt(),
                            deleteChunks,
                            draftToSave,
                            localReleaseYear
                        )
                        return@Button
                    }
                    val persistSubset = inspectedFiles.isNotEmpty() && selectedFileIndices.size < inspectedFiles.size
                    val outIndices = if (persistSubset) selectedFileIndices else emptySet()
                    val outPaths = if (persistSubset) {
                        inspectedFiles
                            .filter { it.index in selectedFileIndices }
                            .map { it.path.ifBlank { it.name } }
                            .toSet()
                    } else {
                        emptySet()
                    }
                    onConfirm(
                        cleanUri,
                        isTorrentFile,
                        chatId,
                        threshold.roundToInt(),
                        chunkMb.roundToInt(),
                        deleteChunks,
                        draftToSave,
                        selectedEngine,
                        outIndices,
                        outPaths
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    when {
                        isLocalMode && localFiles.isEmpty() -> "Pick Audio File(s)"
                        isLocalMode -> "Upload to Telegram (${formatTorrentSize(localFiles.sumOf { it.sizeBytes })})"
                        inspectedFiles.isNotEmpty() && selectedFileIndices.isEmpty() -> "Select at least 1 file"
                        inspectedFiles.isNotEmpty() && selectedFileIndices.size < inspectedFiles.size ->
                            "Transfer ${selectedFileIndices.size} Selected (${formatTorrentSize(selectedTorrentSizeBytes)})"
                        else -> "Start Streaming Transfer"
                    }
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
internal fun CrashBannerCard(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = RelayColors.CoralSoft,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                Icons.Filled.BugReport,
                contentDescription = null,
                tint = RelayColors.Coral
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Previous crash recorded",
                    style = MaterialTheme.typography.titleSmall,
                    color = RelayColors.Coral
                )
                Text(
                    text = "Tap to inspect or copy the debug log.",
                    style = MaterialTheme.typography.bodySmall,
                    color = RelayColors.TextSecondary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CrashLogDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var reportText by remember { mutableStateOf(CrashLogger.readFullReport()) }

    RelayBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Crash & Debug Log",
                style = MaterialTheme.typography.headlineSmall,
                color = RelayColors.TextPrimary
            )
            Surface(
                color = RelayColors.Obsidian,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
            ) {
                SelectionContainer {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = reportText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = RelayColors.TextSecondary
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        CrashLogger.clear()
                        reportText = CrashLogger.readFullReport()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.SurfaceHigh,
                        contentColor = RelayColors.TextSecondary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Clear")
                }
                Button(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("StreamRelay Log", reportText))
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RelayColors.Amber,
                        contentColor = RelayColors.OnAmber
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Copy Log")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
