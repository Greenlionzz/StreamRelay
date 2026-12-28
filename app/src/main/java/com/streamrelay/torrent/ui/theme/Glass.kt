package com.streamrelay.torrent.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Borders disabled — surfaces separate strictly by tonal fill steps. */
val GlassBorder = BorderStroke(width = 0.dp, color = Color.Transparent)

/** Flat deep carbon background — atmospheric glows are strictly scoped to hero/player art. */
fun Modifier.glassBackground(): Modifier = this.background(RelayColors.Obsidian)
