package com.streamrelay.torrent.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Subtle hairline border matching the dark pill and card chrome in the reference UI. */
val GlassBorder = BorderStroke(width = 1.dp, color = Color(0x12FFFFFF))

/** Flat deep carbon background — atmospheric glows are strictly scoped to hero/player art. */
fun Modifier.glassBackground(): Modifier = this.background(RelayColors.Obsidian)
