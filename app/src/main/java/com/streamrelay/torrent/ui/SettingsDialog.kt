package com.streamrelay.torrent.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.streamrelay.torrent.core.player.SleepTimerLogic
import com.streamrelay.torrent.core.seedr.SEEDR_FREE_LIMIT_BYTES
import com.streamrelay.torrent.core.seedr.SeedrDeviceCode
import com.streamrelay.torrent.data.local.ChannelEntity
import com.streamrelay.torrent.data.local.UserPrefs
import com.streamrelay.torrent.ui.theme.GlassBorder
import com.streamrelay.torrent.ui.theme.RelayBottomSheet
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.RelayTextField
import com.streamrelay.torrent.ui.theme.tabular
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    prefs: UserPrefs,
    channels: List<ChannelEntity>,
    syncingGist: Boolean = false,
    seedrDeviceCode: SeedrDeviceCode? = null,
    seedrConnecting: Boolean = false,
    seedrPollStatus: String? = null,
    onSaveSources: (String, Boolean, String, Boolean, String) -> Unit,
    onSavePlaybackSettings: (Boolean, Boolean, Boolean, Int, Int) -> Unit,
    onSaveAutoSleepSettings: (Boolean, Int, Int, Int, Int) -> Unit = { _, _, _, _, _ -> },
    onSaveGoalsAndQueueSettings: (Boolean, Int, Int) -> Unit = { _, _, _ -> },
    onExportBackup: (Uri) -> Unit = {},
    onImportBackup: (Uri) -> Unit = {},
    onSaveGistSettings: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onSyncGistNow: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onLoginSeedrPassword: (String, String) -> Unit = { _, _ -> },
    onStartSeedrAuth: () -> Unit = {},
    onCheckSeedrAuthNow: () -> Unit = {},
    onCancelSeedrAuth: () -> Unit = {},
    onDisconnectSeedr: () -> Unit = {},
    onSaveSeedrAutoDelete: (Boolean) -> Unit = {},
    onRefreshSeedrQuota: () -> Unit = {},
    onSaveUploadConcurrency: (Int) -> Unit = {},
    onSelectDefaultChat: (Long) -> Unit,
    onRefreshChannels: () -> Unit,
    onCreateChannel: (String) -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var abbUrl by remember(prefs.abbBaseUrl) { mutableStateOf(prefs.abbBaseUrl) }
    var abbEnabled by remember(prefs.abbEnabled) { mutableStateOf(prefs.abbEnabled) }
    var exttoUrl by remember(prefs.exttoBaseUrl) { mutableStateOf(prefs.exttoBaseUrl) }
    var exttoEnabled by remember(prefs.exttoEnabled) { mutableStateOf(prefs.exttoEnabled) }
    var country by remember(prefs.discoverCountry) { mutableStateOf(prefs.discoverCountry) }
    var smartRewind by remember(prefs.smartRewindEnabled) { mutableStateOf(prefs.smartRewindEnabled) }
    var skipSilence by remember(prefs.skipSilenceEnabled) { mutableStateOf(prefs.skipSilenceEnabled) }
    var volumeBoost by remember(prefs.volumeBoostEnabled) { mutableStateOf(prefs.volumeBoostEnabled) }
    var skipBackSec by remember(prefs.skipBackSeconds) { mutableStateOf(prefs.skipBackSeconds) }
    var skipForwardSec by remember(prefs.skipForwardSeconds) { mutableStateOf(prefs.skipForwardSeconds) }
    var autoSleepEnabled by remember(prefs.autoSleepEnabled) { mutableStateOf(prefs.autoSleepEnabled) }
    var autoSleepStart by remember(prefs.autoSleepStartMinute) { mutableStateOf(prefs.autoSleepStartMinute) }
    var autoSleepEnd by remember(prefs.autoSleepEndMinute) { mutableStateOf(prefs.autoSleepEndMinute) }
    var autoSleepDuration by remember(prefs.autoSleepDurationMinutes) { mutableStateOf(prefs.autoSleepDurationMinutes) }
    var sleepRewindSec by remember(prefs.sleepRewindSeconds) { mutableStateOf(prefs.sleepRewindSeconds) }
    var autoPlayNext by remember(prefs.autoPlayNextInSeries) { mutableStateOf(prefs.autoPlayNextInSeries) }
    var yearlyGoal by remember(prefs.yearlyBookGoal) { mutableStateOf(prefs.yearlyBookGoal) }
    var dailyGoal by remember(prefs.dailyMinutesGoal) { mutableStateOf(prefs.dailyMinutesGoal) }
    var gistToken by remember(prefs.gistToken) { mutableStateOf(prefs.gistToken) }
    var gistId by remember(prefs.gistId) { mutableStateOf(prefs.gistId) }
    var gistAutoSync by remember(prefs.gistAutoSync) { mutableStateOf(prefs.gistAutoSync) }
    var seedrEmail by remember { mutableStateOf("") }
    var seedrPassword by remember { mutableStateOf("") }
    var newChannelTitle by remember { mutableStateOf("") }
    val syncDateFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onExportBackup(uri) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportBackup(uri) }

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
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = RelayColors.TextPrimary
            )

            // Audiobook Sources
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Audiobook Sources",
                        style = MaterialTheme.typography.titleMedium,
                        color = RelayColors.TextPrimary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AudioBookBay", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Mirror domain for search & direct RSS magnets",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.TextTertiary
                            )
                        }
                        Switch(
                            checked = abbEnabled,
                            onCheckedChange = { abbEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = RelayColors.OnAmber,
                                checkedTrackColor = RelayColors.Amber
                            )
                        )
                    }
                    RelayTextField(
                        value = abbUrl,
                        onValueChange = { abbUrl = it },
                        placeholder = "https://audiobookbay.lu",
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Extto Torrents", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Audiobooks-only search with AJAX magnet fallback",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.TextTertiary
                            )
                        }
                        Switch(
                            checked = exttoEnabled,
                            onCheckedChange = { exttoEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = RelayColors.OnAmber,
                                checkedTrackColor = RelayColors.Amber
                            )
                        )
                    }
                    RelayTextField(
                        value = exttoUrl,
                        onValueChange = { exttoUrl = it },
                        placeholder = "https://extto.org",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Discover Region
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Discover Region",
                        style = MaterialTheme.typography.titleMedium,
                        color = RelayColors.TextPrimary
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("us", "gb", "in", "ca", "au", "de", "fr").forEach { code ->
                            RelayPillChip(
                                label = code.uppercase(),
                                selected = country.equals(code, ignoreCase = true),
                                onClick = { country = code },
                                unselectedContainer = RelayColors.SurfaceHigh
                            )
                        }
                    }
                }
            }

            // Default Telegram Channel
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Default Telegram Channel",
                            style = MaterialTheme.typography.titleMedium,
                            color = RelayColors.TextPrimary
                        )
                        TextButton(onClick = onRefreshChannels) {
                            Text("Refresh", color = RelayColors.Amber)
                        }
                    }
                    if (channels.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            channels.forEach { ch ->
                                RelayPillChip(
                                    label = ch.title,
                                    selected = prefs.defaultChatId == ch.chatId,
                                    onClick = { onSelectDefaultChat(ch.chatId) },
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
                            placeholder = "New private channel name",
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

            // Telegram Uploads
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Telegram Upload Concurrency",
                        style = MaterialTheme.typography.titleMedium,
                        color = RelayColors.TextPrimary
                    )
                    Text(
                        text = "Parallel chunks uploaded at once. Try 1 on free Telegram accounts if uploads burst and pause; 2 or 3 on faster links.",
                        style = MaterialTheme.typography.labelSmall,
                        color = RelayColors.TextTertiary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            1 to "1 (Steady)",
                            2 to "2 (Default)",
                            3 to "3 (Fast)"
                        ).forEach { (count, label) ->
                            RelayPillChip(
                                label = label,
                                selected = prefs.uploadConcurrency == count,
                                onClick = { onSaveUploadConcurrency(count) },
                                unselectedContainer = RelayColors.SurfaceHigh
                            )
                        }
                    }
                }
            }

            // Audiobook Playback
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Audiobook Playback",
                        style = MaterialTheme.typography.titleMedium,
                        color = RelayColors.TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Smart Rewind on Resume", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Auto-rewinds 5s–30s based on pause duration (30s after 1 hr)",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.TextTertiary
                            )
                        }
                        Switch(
                            checked = smartRewind,
                            onCheckedChange = { smartRewind = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = RelayColors.OnAmber,
                                checkedTrackColor = RelayColors.Amber
                            )
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Skip Silence", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Tightens long silent pauses during narration",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.TextTertiary
                            )
                        }
                        Switch(
                            checked = skipSilence,
                            onCheckedChange = { skipSilence = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = RelayColors.OnAmber,
                                checkedTrackColor = RelayColors.Amber
                            )
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Voice Boost (+6 dB)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Raises loudness for quiet audiobooks",
                                style = MaterialTheme.typography.labelSmall,
                                color = RelayColors.TextTertiary
                            )
                        }
                        Switch(
                            checked = volumeBoost,
                            onCheckedChange = { volumeBoost = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = RelayColors.OnAmber,
                                checkedTrackColor = RelayColors.Amber
                            )
                        )
                    }
                    Text(
                        text = "Skip Back Interval",
                        style = MaterialTheme.typography.labelMedium,
                        color = RelayColors.TextSecondary
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(5, 10, 15, 30).forEach { sec ->
                            RelayPillChip(
                                label = "${sec}s",
                                selected = skipBackSec == sec,
                                onClick = { skipBackSec = sec },
                                unselectedContainer = RelayColors.SurfaceHigh
                            )
                        }
                    }
                    Text(
                        text = "Skip Forward Interval",
                        style = MaterialTheme.typography.labelMedium,
                        color = RelayColors.TextSecondary
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15, 30, 45, 60).forEach { sec ->
                            RelayPillChip(
                                label = "${sec}s",
                                selected = skipForwardSec == sec,
                                onClick = { skipForwardSec = sec },
                                unselectedContainer = RelayColors.SurfaceHigh
                            )
                        }
                    }
                }
            }

            // Cross-Device Sync (GitHub Gist)
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Cross-Device Sync (GitHub Gist)",
                        style = MaterialTheme.typography.titleMedium,
                        color = RelayColors.TextPrimary
                    )
                    Text(
                        text = "Syncs Continue Listening positions, uploaded book covers, speeds, finished status, and bookmarks across devices via a private GitHub Gist. Just enter the same token on both devices — it auto-finds your existing Gist.",
                        style = MaterialTheme.typography.labelSmall,
                        color = RelayColors.TextTertiary
                    )
                    RelayTextField(
                        value = gistToken,
                        onValueChange = { gistToken = it },
                        placeholder = "GitHub token (gist scope)",
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    RelayTextField(
                        value = gistId,
                        onValueChange = { gistId = it },
                        placeholder = "Gist ID or URL (auto-finds existing)",
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (prefs.gistId.isNotBlank()) {
                        Text(
                            text = "Active Gist ID: ${prefs.gistId}",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = RelayColors.Amber,
                            maxLines = 1
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-sync on pause & startup", style = MaterialTheme.typography.titleSmall)
                            val statusText = when {
                                prefs.gistLastSyncStatus.isNotBlank() && prefs.gistLastSyncAt > 0L ->
                                    "${prefs.gistLastSyncStatus} · ${syncDateFormat.format(Date(prefs.gistLastSyncAt))}"
                                prefs.gistLastSyncStatus.isNotBlank() -> prefs.gistLastSyncStatus
                                else -> "Not synced yet"
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = if (prefs.gistLastSyncStatus.startsWith("Error")) {
                                    RelayColors.Coral
                                } else {
                                    RelayColors.TextTertiary
                                }
                            )
                        }
                        Switch(
                            checked = gistAutoSync,
                            onCheckedChange = { gistAutoSync = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = RelayColors.OnAmber,
                                checkedTrackColor = RelayColors.Amber
                            )
                        )
                    }
                    FilledTonalButton(
                        enabled = gistToken.isNotBlank() && !syncingGist,
                        onClick = { onSyncGistNow(gistToken, gistId, gistAutoSync) },
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = RelayColors.SurfaceHigh,
                            contentColor = RelayColors.Amber
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        if (syncingGist) {
                            CircularProgressIndicator(
                                color = RelayColors.Amber,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Syncing…")
                        } else {
                            Text("Sync Now")
                        }
                    }
                }
            }

            // Seedr Cloud (Optional Fast Cloud Fetch for ≤ 2 GB files)
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Seedr Cloud (Optional)",
                        style = MaterialTheme.typography.titleMedium,
                        color = RelayColors.TextPrimary
                    )
                    Text(
                        text = "Direct P2P stays default. Use Seedr for slow/old torrents up to 2 GB (free account). Your password is sent once to Seedr for a token and never stored.",
                        style = MaterialTheme.typography.labelSmall,
                        color = RelayColors.TextTertiary
                    )
                    if (prefs.hasSeedr) {
                        val usedText = ByteFormat.bytes(prefs.seedrSpaceUsedBytes)
                        val maxText = ByteFormat.bytes(prefs.seedrSpaceMaxBytes)
                        val freeNote = if (prefs.seedrSpaceMaxBytes <= SEEDR_FREE_LIMIT_BYTES) " · Free cap 2 GB" else ""
                        Text(
                            text = "Connected · $usedText / $maxText used$freeNote",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = RelayColors.Emerald
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-delete from Seedr after upload", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Frees your 2 GB slot automatically once Telegram upload completes.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RelayColors.TextTertiary
                                )
                            }
                            Switch(
                                checked = prefs.seedrAutoDelete,
                                onCheckedChange = onSaveSeedrAutoDelete,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = RelayColors.OnAmber,
                                    checkedTrackColor = RelayColors.Amber
                                )
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onRefreshSeedrQuota,
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = RelayColors.SurfaceHigh,
                                    contentColor = RelayColors.TextPrimary
                                ),
                                modifier = Modifier.weight(1f).height(42.dp)
                            ) {
                                Text("Refresh Quota")
                            }
                            FilledTonalButton(
                                onClick = onDisconnectSeedr,
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = RelayColors.CoralSoft,
                                    contentColor = RelayColors.Coral
                                ),
                                modifier = Modifier.weight(1f).height(42.dp)
                            ) {
                                Text("Disconnect")
                            }
                        }
                    } else if (seedrDeviceCode != null) {
                        Surface(
                            color = RelayColors.SurfaceHigh,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Enter this code at ${seedrDeviceCode.verificationUrl}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RelayColors.TextSecondary
                                )
                                Text(
                                    text = seedrDeviceCode.userCode,
                                    style = MaterialTheme.typography.headlineMedium.tabular(),
                                    color = RelayColors.Amber
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = RelayColors.Amber,
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        text = seedrPollStatus ?: "Waiting for authorization…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (
                                            seedrPollStatus != null &&
                                            (seedrPollStatus.startsWith("HTTP") ||
                                                seedrPollStatus.startsWith("Unexpected") ||
                                                seedrPollStatus.startsWith("Network"))
                                        ) {
                                            RelayColors.Coral
                                        } else {
                                            RelayColors.TextTertiary
                                        }
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { clipboard.setText(AnnotatedString(seedrDeviceCode.userCode)) },
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = RelayColors.SurfaceHigh,
                                    contentColor = RelayColors.TextPrimary
                                ),
                                modifier = Modifier.weight(1f).height(42.dp)
                            ) {
                                Text("Copy Code")
                            }
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(seedrDeviceCode.verificationUrl))
                                        )
                                    }
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RelayColors.Amber,
                                    contentColor = RelayColors.OnAmber
                                ),
                                modifier = Modifier.weight(1f).height(42.dp)
                            ) {
                                Text("Open Browser")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = onCheckSeedrAuthNow) {
                                Text("Check Now", color = RelayColors.Amber)
                            }
                            Spacer(Modifier.width(12.dp))
                            TextButton(onClick = onCancelSeedrAuth) {
                                Text("Cancel", color = RelayColors.TextTertiary)
                            }
                        }
                    } else {
                        RelayTextField(
                            value = seedrEmail,
                            onValueChange = { seedrEmail = it },
                            placeholder = "Seedr Email",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        RelayTextField(
                            value = seedrPassword,
                            onValueChange = { seedrPassword = it },
                            placeholder = "Seedr Password",
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (!seedrPollStatus.isNullOrBlank()) {
                            Text(
                                text = seedrPollStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (seedrPollStatus.startsWith("Signing in")) {
                                    RelayColors.TextSecondary
                                } else {
                                    RelayColors.Coral
                                }
                            )
                        }
                        Button(
                            enabled = !seedrConnecting && seedrEmail.isNotBlank() && seedrPassword.isNotBlank(),
                            onClick = { onLoginSeedrPassword(seedrEmail, seedrPassword) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RelayColors.Amber,
                                contentColor = RelayColors.OnAmber
                            ),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            if (seedrConnecting) {
                                CircularProgressIndicator(
                                    color = RelayColors.OnAmber,
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Signing in…")
                            } else {
                                Text("Sign In to Seedr")
                            }
                        }
                        TextButton(
                            enabled = !seedrConnecting,
                            onClick = onStartSeedrAuth,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Use Device Code (legacy)", color = RelayColors.TextTertiary)
                        }
                    }
                }
            }

            // Auto Sleep Timer
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto Sleep Timer", style = MaterialTheme.typography.titleMedium, color = RelayColors.TextPrimary)
                            Text(
                                "Auto-arm between ${SleepTimerLogic.formatMinuteOfDay(autoSleepStart)} and ${SleepTimerLogic.formatMinuteOfDay(autoSleepEnd)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = RelayColors.TextTertiary
                            )
                        }
                        Switch(
                            checked = autoSleepEnabled,
                            onCheckedChange = { autoSleepEnabled = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = RelayColors.OnAmber, checkedTrackColor = RelayColors.Amber)
                        )
                    }
                    if (autoSleepEnabled) {
                        Text("Bedtime window start", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(21 * 60 to "21:00", 22 * 60 to "22:00", 22 * 60 + 30 to "22:30", 23 * 60 to "23:00").forEach { (m, label) ->
                                RelayPillChip(label = label, selected = autoSleepStart == m, onClick = { autoSleepStart = m }, unselectedContainer = RelayColors.SurfaceHigh)
                            }
                        }
                        Text("Duration", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 20, 30, 45, 60).forEach { m ->
                                RelayPillChip(label = "${m}m", selected = autoSleepDuration == m, onClick = { autoSleepDuration = m }, unselectedContainer = RelayColors.SurfaceHigh)
                            }
                        }
                    }
                    Text("Rewind after sleep pause", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "1m", 120 to "2m").forEach { (sec, label) ->
                            RelayPillChip(label = label, selected = sleepRewindSec == sec, onClick = { sleepRewindSec = sec }, unselectedContainer = RelayColors.SurfaceHigh)
                        }
                    }
                }
            }

            // Queue & Goals
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Queue & Goals", style = MaterialTheme.typography.titleMedium, color = RelayColors.TextPrimary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-play next in series", style = MaterialTheme.typography.titleSmall)
                            Text("Starts the next book in the same series when one finishes", style = MaterialTheme.typography.labelSmall, color = RelayColors.TextTertiary)
                        }
                        Switch(
                            checked = autoPlayNext,
                            onCheckedChange = { autoPlayNext = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = RelayColors.OnAmber, checkedTrackColor = RelayColors.Amber)
                        )
                    }
                    Text("Daily listening goal", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 45, 60, 90).forEach { m ->
                            RelayPillChip(label = "${m}m", selected = dailyGoal == m, onClick = { dailyGoal = m }, unselectedContainer = RelayColors.SurfaceHigh)
                        }
                    }
                    Text("Yearly books goal", style = MaterialTheme.typography.labelMedium, color = RelayColors.TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(6, 12, 24, 36, 52).forEach { b ->
                            RelayPillChip(label = "$b", selected = yearlyGoal == b, onClick = { yearlyGoal = b }, unselectedContainer = RelayColors.SurfaceHigh)
                        }
                    }
                }
            }

            // Backup & Restore
            Surface(
                color = RelayColors.SurfaceCard,
                border = GlassBorder,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Backup & Restore", style = MaterialTheme.typography.titleMedium, color = RelayColors.TextPrimary)
                    Text(
                        text = buildString {
                            append("Exports library metadata, series, collections, chapters, bookmarks, RSS feeds, and listening stats. Telegram login & GitHub token are never included.")
                            if (prefs.lastBackupAt > 0L) append("\nLast backup: ${syncDateFormat.format(Date(prefs.lastBackupAt))}")
                        },
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = RelayColors.TextTertiary
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = { exportLauncher.launch("streamrelay-backup.json") },
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = RelayColors.SurfaceHigh, contentColor = RelayColors.TextPrimary),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) { Text("Export JSON") }
                        FilledTonalButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = RelayColors.SurfaceHigh, contentColor = RelayColors.AmberBright),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) { Text("Import JSON") }
                    }
                }
            }

            // Account
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        onLogout()
                        onDismiss()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RelayColors.CoralSoft,
                        contentColor = RelayColors.Coral
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text("Sign Out")
                }
                Button(
                    onClick = {
                        onSaveSources(abbUrl, abbEnabled, exttoUrl, exttoEnabled, country)
                        onSavePlaybackSettings(smartRewind, skipSilence, volumeBoost, skipBackSec, skipForwardSec)
                        onSaveAutoSleepSettings(autoSleepEnabled, autoSleepStart, autoSleepEnd, autoSleepDuration, sleepRewindSec)
                        onSaveGoalsAndQueueSettings(autoPlayNext, yearlyGoal, dailyGoal)
                        onSaveGistSettings(gistToken, gistId, gistAutoSync)
                        onDismiss()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RelayColors.Amber,
                        contentColor = RelayColors.OnAmber
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text("Save Changes")
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
