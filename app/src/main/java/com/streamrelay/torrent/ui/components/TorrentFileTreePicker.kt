package com.streamrelay.torrent.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.streamrelay.torrent.core.torrent.SelectionState
import com.streamrelay.torrent.core.torrent.TorrentFileInfo
import com.streamrelay.torrent.core.torrent.TorrentFileTree
import com.streamrelay.torrent.core.torrent.TorrentFileNode
import com.streamrelay.torrent.core.torrent.TorrentFolderNode
import com.streamrelay.torrent.core.torrent.TorrentTreeNode
import com.streamrelay.torrent.ui.theme.RelayColors
import com.streamrelay.torrent.ui.theme.RelayMotion
import com.streamrelay.torrent.ui.theme.RelayPillChip
import com.streamrelay.torrent.ui.theme.tabular
import java.util.Locale

internal fun formatTorrentSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

/**
 * Flat borderless obsidian expandable folder/subfolder/file tree selector with tri-state
 * checkboxes, All/Audio/None quick shortcuts, and live selected size summary.
 */
@Composable
internal fun TorrentFileTreePicker(
    files: List<TorrentFileInfo>,
    selectedIndices: Set<Int>,
    onSelectionChange: (Set<Int>) -> Unit,
    modifier: Modifier = Modifier
) {
    val tree = remember(files) { TorrentFileTree.build(files) }
    val allIndices = remember(files) { files.map { it.index }.toSet() }
    val audioIndices = remember(files) { TorrentFileTree.audioIndices(files) }
    val totalSizeBytes = remember(files) { files.sumOf { it.sizeBytes } }
    val selectedSizeBytes = remember(files, selectedIndices) {
        TorrentFileTree.selectedSizeBytes(files, selectedIndices)
    }

    val expanded = remember(files) {
        mutableStateMapOf<String, Boolean>().apply {
            val expandAll = files.size <= 16
            fun seed(nodes: List<TorrentTreeNode>, depth: Int) {
                for (node in nodes) {
                    if (node is TorrentFolderNode) {
                        put(node.key, expandAll || depth == 0)
                        seed(node.children, depth + 1)
                    }
                }
            }
            seed(tree, 0)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Summary header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Selected: ${formatTorrentSize(selectedSizeBytes)} / ${formatTorrentSize(totalSizeBytes)}",
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = if (selectedIndices.isEmpty()) RelayColors.Coral else RelayColors.AmberBright,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${selectedIndices.size}/${files.size} files",
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = RelayColors.TextTertiary
            )
        }

        // Quick selection pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RelayPillChip(
                label = "All",
                selected = selectedIndices.size == allIndices.size && allIndices.isNotEmpty(),
                onClick = { onSelectionChange(allIndices) },
                unselectedContainer = RelayColors.SurfaceHigh
            )
            if (audioIndices.isNotEmpty() && audioIndices.size < allIndices.size) {
                RelayPillChip(
                    label = "Audio (${audioIndices.size})",
                    selected = selectedIndices == audioIndices,
                    onClick = { onSelectionChange(audioIndices) },
                    unselectedContainer = RelayColors.SurfaceHigh
                )
            }
            RelayPillChip(
                label = "None",
                selected = selectedIndices.isEmpty(),
                onClick = { onSelectionChange(emptySet()) },
                unselectedContainer = RelayColors.SurfaceHigh
            )
        }

        // Bounded scrollable tree container
        Surface(
            color = RelayColors.Obsidian,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp)
            ) {
                tree.forEachIndexed { index, node ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = RelayColors.SurfaceHigh.copy(alpha = 0.65f),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                    TreeNodeRow(
                        node = node,
                        depth = 0,
                        selectedIndices = selectedIndices,
                        isExpanded = { key -> expanded[key] == true },
                        onToggleExpand = { key -> expanded[key] = !(expanded[key] == true) },
                        onToggleSelection = { target ->
                            onSelectionChange(TorrentFileTree.toggleNode(target, selectedIndices))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TreeNodeRow(
    node: TorrentTreeNode,
    depth: Int,
    selectedIndices: Set<Int>,
    isExpanded: (String) -> Boolean,
    onToggleExpand: (String) -> Unit,
    onToggleSelection: (TorrentTreeNode) -> Unit
) {
    val startIndent = (8 + (depth.coerceAtMost(5) * 16)).dp
    when (node) {
        is TorrentFolderNode -> {
            val open = isExpanded(node.key)
            val selState = TorrentFileTree.selectionState(node, selectedIndices)
            val toggleable = when (selState) {
                SelectionState.CHECKED -> ToggleableState.On
                SelectionState.INDETERMINATE -> ToggleableState.Indeterminate
                SelectionState.UNCHECKED -> ToggleableState.Off
            }
            val activeTint = if (selState != SelectionState.UNCHECKED) {
                RelayColors.Amber
            } else {
                RelayColors.TextTertiary
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onToggleExpand(node.key) }
                    .padding(start = startIndent, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (open) {
                        Icons.Filled.KeyboardArrowDown
                    } else {
                        Icons.AutoMirrored.Filled.KeyboardArrowRight
                    },
                    contentDescription = if (open) "Collapse folder" else "Expand folder",
                    tint = RelayColors.TextTertiary,
                    modifier = Modifier.size(18.dp)
                )
                TriStateCheckbox(
                    state = toggleable,
                    onClick = { onToggleSelection(node) },
                    colors = CheckboxDefaults.colors(
                        checkedColor = RelayColors.Amber,
                        uncheckedColor = RelayColors.TextTertiary,
                        checkmarkColor = RelayColors.OnAmber
                    ),
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (open) Icons.Filled.FolderOpen else Icons.Filled.Folder,
                    contentDescription = null,
                    tint = activeTint,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selState != SelectionState.UNCHECKED) {
                            RelayColors.TextPrimary
                        } else {
                            RelayColors.TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${node.fileCount} ${if (node.fileCount == 1) "file" else "files"} · ${formatTorrentSize(node.totalSizeBytes)}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = RelayColors.TextTertiary,
                        maxLines = 1
                    )
                }
            }

            AnimatedVisibility(
                visible = open,
                enter = expandVertically(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut)) +
                    fadeIn(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut)),
                exit = shrinkVertically(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut)) +
                    fadeOut(tween(RelayMotion.StateMs, easing = RelayMotion.EaseOut))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    node.children.forEach { child ->
                        TreeNodeRow(
                            node = child,
                            depth = depth + 1,
                            selectedIndices = selectedIndices,
                            isExpanded = isExpanded,
                            onToggleExpand = onToggleExpand,
                            onToggleSelection = onToggleSelection
                        )
                    }
                }
            }
        }

        is TorrentFileNode -> {
            val isSelected = node.file.index in selectedIndices
            val isAudio = TorrentFileTree.isAudioFile(node.name)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (isSelected) RelayColors.AmberSoft.copy(alpha = 0.22f) else RelayColors.Obsidian
                    )
                    .clickable { onToggleSelection(node) }
                    .padding(start = startIndent + 18.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelection(node) },
                    colors = CheckboxDefaults.colors(
                        checkedColor = RelayColors.Amber,
                        uncheckedColor = RelayColors.TextTertiary,
                        checkmarkColor = RelayColors.OnAmber
                    ),
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (isAudio) Icons.Filled.AudioFile else Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = when {
                        isSelected && isAudio -> RelayColors.Amber
                        isSelected -> RelayColors.TextSecondary
                        else -> RelayColors.TextTertiary.copy(alpha = 0.7f)
                    },
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSelected) RelayColors.TextPrimary else RelayColors.TextTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatTorrentSize(node.file.sizeBytes),
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = if (isSelected) RelayColors.TextSecondary else RelayColors.TextTertiary
                )
            }
        }
    }
}
