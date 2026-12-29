package com.streamrelay.torrent.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsDialog(
    prefs: UserPrefs,
    channels: List<ChannelEntity>,
    syncingGist: Boolean = false,
    onSaveSources: (String, Boolean, String, Boolean, String) -> Unit,
    onSavePlaybackSettings: (Boolean, Boolean, Boolean, Int, Int) -> Unit,
    onSaveGistSettings: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onSyncGistNow: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onSelectDefaultChat: (Long) -> Unit,
    onRefreshChannels: () -> Unit,
    onCreateChannel: (String) -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit
) {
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
    var gistToken by remember(prefs.gistToken) { mutableStateOf(prefs.gistToken) }
    var gistId by remember(prefs.gistId) { mutableStateOf(prefs.gistId) }
    var gistAutoSync by remember(prefs.gistAutoSync) { mutableStateOf(prefs.gistAutoSync) }
    var newChannelTitle by remember { mutableStateOf("") }
    val syncDateFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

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
                        text = "Syncs Continue Listening positions, speeds, finished status, and bookmarks across devices via a private GitHub Gist.",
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
                        placeholder = "Gist ID (leave blank to auto-create)",
                        modifier = Modifier.fillMaxWidth()
                    )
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
