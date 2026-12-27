package com.streamrelay.torrent.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.streamrelay.torrent.data.local.ChannelEntity
import com.streamrelay.torrent.data.local.UserPrefs

@Composable
fun SettingsDialog(
    prefs: UserPrefs,
    channels: List<ChannelEntity>,
    onSaveSources: (String, Boolean, String, Boolean, String) -> Unit,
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
    var newChannelTitle by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Audiobook Sources", style = MaterialTheme.typography.titleSmall)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = abbEnabled, onCheckedChange = { abbEnabled = it })
                    Text("AudioBookBay", style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(
                    value = abbUrl,
                    onValueChange = { abbUrl = it },
                    label = { Text("AudioBookBay base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = exttoEnabled, onCheckedChange = { exttoEnabled = it })
                    Text("Extto", style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(
                    value = exttoUrl,
                    onValueChange = { exttoUrl = it },
                    label = { Text("Extto base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()

                Text("Discover Region", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("us", "gb", "in", "ca", "au", "de", "fr").forEach { code ->
                        FilterChip(
                            selected = country.equals(code, ignoreCase = true),
                            onClick = { country = code },
                            label = { Text(code.uppercase()) }
                        )
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Default Channel", style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = onRefreshChannels) { Text("Refresh") }
                }
                channels.forEach { ch ->
                    FilterChip(
                        selected = prefs.defaultChatId == ch.chatId,
                        onClick = { onSelectDefaultChat(ch.chatId) },
                        label = { Text(ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                        label = { Text("New private channel") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = newChannelTitle.isNotBlank(),
                        onClick = {
                            onCreateChannel(newChannelTitle)
                            newChannelTitle = ""
                        }
                    ) {
                        Text("Create")
                    }
                }

                HorizontalDivider()

                OutlinedButton(
                    onClick = {
                        onLogout()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sign Out of Telegram")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSaveSources(abbUrl, abbEnabled, exttoUrl, exttoEnabled, country)
                    onDismiss()
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
