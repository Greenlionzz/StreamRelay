package com.streamrelay.torrent.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Neutralized on main (frosted glass borders live on the ui/frosted-glass branch). */
val GlassBorder = BorderStroke(width = 0.dp, color = Color.Transparent)

/** Flat obsidian background on main — zero radial glows. */
fun Modifier.glassBackground(): Modifier = this.background(RelayColors.Obsidian)
