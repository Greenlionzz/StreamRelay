package com.streamrelay.torrent.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.pipeline.PipelineProgress
import com.streamrelay.torrent.core.telegram.TelegramAuthState
import com.streamrelay.torrent.core.torrent.TorrentPipelineStatus
import com.streamrelay.torrent.data.local.ChannelEntity
import com.streamrelay.torrent.data.local.TorrentTaskEntity
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun StreamRelayRoot(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val hasUnseenCrash by CrashLogger.hasUnseenCrash.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCrashLog by remember { mutableStateOf(false) }

    LaunchedEffect(state.errorBanner) {
        state.errorBanner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    if (showCrashLog) {
        CrashLogDialog(
            onDismiss = {
                CrashLogger.dismissCrashBanner()
                showCrashLog = false
            }
        )
    }

    if (state.authState is TelegramAuthState.Ready) {
        PipelineHomeScreen(
            state = state,
            hasUnseenCrash = hasUnseenCrash,
            onOpenCrashLog = { showCrashLog = true },
            snackbarHostState = snackbarHostState,
            viewModel = viewModel
        )
    } else {
        TelegramLoginScreen(
            state = state,
            hasUnseenCrash = hasUnseenCrash,
            onOpenCrashLog = { showCrashLog = true },
            snackbarHostState = snackbarHostState,
            viewModel = viewModel
        )
    }
}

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
        topBar = {
            TopAppBar(
                title = { Text("StreamRelay — Sign in") },
                actions = {
                    IconButton(onClick = onOpenCrashLog) {
                        Icon(Icons.Filled.BugReport, contentDescription = "Crash & debug log")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (hasUnseenCrash) {
                CrashBannerCard(onClick = onOpenCrashLog)
            }
            Text(
                text = "Connect your Telegram account to stream sequential torrent chunks into private channels.",
                style = MaterialTheme.typography.bodyMedium
            )

            when (val auth = state.authState) {
                is TelegramAuthState.Uninitialized,
                is TelegramAuthState.Error -> {
                    if (auth is TelegramAuthState.Error) {
                        Text(
                            text = auth.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedTextField(
                        value = apiId,
                        onValueChange = { apiId = it },
                        label = { Text("Telegram API ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiHash,
                        onValueChange = { apiHash = it },
                        label = { Text("Telegram API Hash") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { viewModel.saveAndStartTelegram(apiId, apiHash) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Continue")
                    }
                    Text(
                        text = "Get API credentials from my.telegram.org.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is TelegramAuthState.WaitingForPhone -> {
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("Phone number (+country code)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { viewModel.submitPhone(phone) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Send Code")
                    }
                }

                is TelegramAuthState.WaitingForCode -> {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("Login Code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { viewModel.submitCode(code) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Verify Code")
                    }
                }

                is TelegramAuthState.WaitingForPassword -> {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(auth.hint?.let { "2FA Password ($it)" } ?: "2FA Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { viewModel.submitPassword(password) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Sign In")
                    }
                }

                is TelegramAuthState.LoggingOut -> Text("Signing out…")
                is TelegramAuthState.Ready -> Unit
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PipelineHomeScreen(
    state: MainUiState,
    hasUnseenCrash: Boolean,
    onOpenCrashLog: () -> Unit,
    snackbarHostState: SnackbarHostState,
    viewModel: MainViewModel
) {
    var showAddDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.pendingSourceUri) {
        if (state.pendingSourceUri != null) {
            showAddDialog = true
        }
    }

    if (showAddDialog) {
        AddTorrentDialog(
            initialSourceUri = state.pendingSourceUri.orEmpty(),
            initialIsTorrentFile = state.pendingIsTorrentFile,
            channels = state.channels,
            defaultChatId = state.prefs.defaultChatId,
            defaultThreshold = state.prefs.defaultThresholdPercent,
            defaultChunkMb = state.prefs.defaultChunkSizeMb,
            defaultDeleteChunks = state.prefs.deleteChunksAfterUpload,
            onRefreshChannels = viewModel::refreshChannels,
            onCreateChannel = viewModel::createPrivateChannel,
            onPickTorrentUri = viewModel::copyTorrentToCache,
            onDismiss = {
                showAddDialog = false
                viewModel.consumePendingSource()
            },
            onConfirm = { uri, isFile, chatId, threshold, chunkMb, deleteChunks ->
                showAddDialog = false
                viewModel.consumePendingSource()
                viewModel.addTorrent(uri, isFile, chatId, threshold, chunkMb, deleteChunks)
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("StreamRelay") },
                actions = {
                    IconButton(onClick = onOpenCrashLog) {
                        Icon(Icons.Filled.BugReport, contentDescription = "Crash & debug log")
                    }
                    IconButton(onClick = viewModel::refreshChannels) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh channels")
                    }
                    IconButton(onClick = viewModel::logout) {
                        Icon(Icons.Filled.Logout, contentDescription = "Sign out")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddDialog = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add Torrent") }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        if (state.tasks.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (hasUnseenCrash) {
                    CrashBannerCard(onClick = onOpenCrashLog)
                }
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No active torrent streams",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Tap Add Torrent or open a magnet link to begin.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (hasUnseenCrash) {
                    item(key = "crash_banner") {
                        CrashBannerCard(onClick = onOpenCrashLog)
                    }
                }
                items(state.tasks, key = { it.id }) { task ->
                    TorrentTaskCard(
                        task = task,
                        live = state.liveProgress[task.id],
                        onPause = { viewModel.pauseTorrent(task.id) },
                        onResume = { viewModel.resumeTorrent(task.id) },
                        onCancel = { viewModel.cancelTorrent(task.id) },
                        onDelete = { viewModel.deleteTask(task.id) }
                    )
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }
}

@Composable
internal fun TorrentTaskCard(
    task: TorrentTaskEntity,
    live: PipelineProgress?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val status = live?.status ?: TorrentPipelineStatus.fromStored(task.status)
    val total = maxOf(task.totalSizeBytes, live?.totalSizeBytes ?: 0L)
    val downloaded = maxOf(task.downloadedBytes, live?.downloadedBytes ?: 0L)
    val uploaded = maxOf(task.uploadedBytes, live?.uploadedBytes ?: 0L)
    val dlSpeed = live?.downloadSpeedBytesPerSec ?: 0L
    val ulSpeed = live?.uploadSpeedBytesPerSec ?: 0L
    val peers = live?.peers ?: 0

    val dlFraction = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val ulFraction = if (total > 0L) (uploaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val statusLabel = if (status == TorrentPipelineStatus.BUFFERING) {
        "Buffering to ${task.thresholdPercent}%"
    } else {
        status.label
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = live?.name?.ifBlank { task.name } ?: task.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Torrent Download", style = MaterialTheme.typography.labelSmall)
                    val speedText = if (dlSpeed > 0) " · ${ByteFormat.speed(dlSpeed)}" else ""
                    val peerText = if (peers > 0 && !status.isTerminal) " · $peers peers" else ""
                    Text(
                        text = "${(dlFraction * 100).toInt()}%$speedText$peerText",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                LinearProgressIndicator(progress = { dlFraction }, modifier = Modifier.fillMaxWidth())
                val contiguous = maxOf(task.contiguousBytes, live?.contiguousBytes ?: 0L)
                val dlSubText = if (!status.isTerminal && contiguous < downloaded) {
                    "${ByteFormat.bytes(downloaded)} / ${ByteFormat.bytes(total)} (contiguous: ${ByteFormat.bytes(contiguous)})"
                } else {
                    "${ByteFormat.bytes(downloaded)} / ${ByteFormat.bytes(total)}"
                }
                Text(
                    text = dlSubText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Telegram Upload", style = MaterialTheme.typography.labelSmall)
                    val speedText = if (ulSpeed > 0) " · ${ByteFormat.speed(ulSpeed)}" else ""
                    Text(
                        text = "${(ulFraction * 100).toInt()}%$speedText",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                LinearProgressIndicator(
                    progress = { ulFraction },
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.fillMaxWidth()
                )
                val triggerText = if (uploaded == 0L && total > 0L && !status.isTerminal) {
                    val byPct = (total * task.thresholdPercent.toLong()) / 100L
                    val trigger = minOf(byPct, task.chunkSizeBytes).coerceAtLeast(1L)
                    " · starts at ${ByteFormat.bytes(trigger)} contiguous"
                } else {
                    ""
                }
                Text(
                    text = "${ByteFormat.bytes(uploaded)} / ${ByteFormat.bytes(total)}$triggerText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            task.errorMessage?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                if (status.isTerminal) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove")
                    }
                } else {
                    if (status == TorrentPipelineStatus.PAUSED) {
                        IconButton(onClick = onResume) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Resume")
                        }
                    } else {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Filled.Pause, contentDescription = "Pause")
                        }
                    }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel")
                    }
                }
            }
        }
    }
}

@Composable
internal fun AddTorrentDialog(
    initialSourceUri: String,
    initialIsTorrentFile: Boolean,
    channels: List<ChannelEntity>,
    defaultChatId: Long?,
    defaultThreshold: Int,
    defaultChunkMb: Int,
    defaultDeleteChunks: Boolean,
    onRefreshChannels: () -> Unit,
    onCreateChannel: (String) -> Unit,
    onPickTorrentUri: suspend (android.net.Uri) -> String?,
    onDismiss: () -> Unit,
    onConfirm: (String, Boolean, Long, Int, Int, Boolean) -> Unit
) {
    var sourceUri by remember(initialSourceUri) { mutableStateOf(initialSourceUri) }
    var isTorrentFile by remember(initialIsTorrentFile) { mutableStateOf(initialIsTorrentFile) }
    var selectedChatId by remember(defaultChatId, channels) {
        mutableStateOf(defaultChatId ?: channels.firstOrNull()?.chatId)
    }
    var newChannelTitle by remember { mutableStateOf("") }
    var threshold by remember { mutableFloatStateOf(defaultThreshold.toFloat()) }
    var chunkMb by remember { mutableFloatStateOf(defaultChunkMb.toFloat()) }
    var deleteChunks by remember { mutableStateOf(defaultDeleteChunks) }
    val scope = rememberCoroutineScope()

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val path = onPickTorrentUri(uri)
                if (path != null) {
                    isTorrentFile = true
                    sourceUri = path
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Torrent Stream") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isTorrentFile,
                        onClick = { isTorrentFile = false },
                        label = { Text("Magnet") }
                    )
                    FilterChip(
                        selected = isTorrentFile,
                        onClick = { isTorrentFile = true },
                        label = { Text(".torrent File") }
                    )
                }

                OutlinedTextField(
                    value = sourceUri,
                    onValueChange = { sourceUri = it },
                    label = { Text(if (isTorrentFile) "Torrent file path" else "magnet:?xt=urn:btih:...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (isTorrentFile) {
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("application/x-bittorrent", "*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text("Pick .torrent file")
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Private Channel", style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = onRefreshChannels) { Text("Refresh") }
                }

                channels.forEach { channel ->
                    FilterChip(
                        selected = selectedChatId == channel.chatId,
                        onClick = { selectedChatId = channel.chatId },
                        label = { Text(channel.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newChannelTitle,
                        onValueChange = { newChannelTitle = it },
                        label = { Text("New channel name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = newChannelTitle.isNotBlank(),
                        onClick = {
                            onCreateChannel(newChannelTitle)
                            newChannelTitle = ""
                        }
                    ) { Text("Create") }
                }

                HorizontalDivider()

                Column {
                    Text(
                        text = "Start upload threshold: ${threshold.roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = threshold,
                        onValueChange = { threshold = it },
                        valueRange = 1f..50f
                    )
                }

                Column {
                    Text(
                        text = "Chunk size: ${chunkMb.roundToInt()} MB",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = chunkMb,
                        onValueChange = { chunkMb = it },
                        valueRange = 10f..500f
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = deleteChunks, onCheckedChange = { deleteChunks = it })
                    Text("Clean up temp & downloaded files after upload", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = sourceUri.isNotBlank() && selectedChatId != null,
                onClick = {
                    val chatId = selectedChatId ?: return@TextButton
                    onConfirm(
                        sourceUri.trim(),
                        isTorrentFile,
                        chatId,
                        threshold.roundToInt(),
                        chunkMb.roundToInt(),
                        deleteChunks
                    )
                }
            ) {
                Text("Start")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
internal fun CrashBannerCard(onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                Icons.Filled.BugReport,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Previous crash recorded",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = "Tap to inspect or copy the crash log.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

@Composable
internal fun CrashLogDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var reportText by remember { mutableStateOf(CrashLogger.readFullReport()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Crash & Debug Log") },
        text = {
            SelectionContainer {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    Text(
                        text = reportText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("StreamRelay Log", reportText))
                }
            ) {
                Text("Copy")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        CrashLogger.clear()
                        reportText = CrashLogger.readFullReport()
                    }
                ) {
                    Text("Clear")
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    )
}
