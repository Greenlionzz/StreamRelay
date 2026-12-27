package com.streamrelay.torrent.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Hairline edge that is brighter at the top, like light catching a pane of glass. */
val GlassBorder = BorderStroke(
    width = 1.dp,
    brush = Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x0AFFFFFF)))
)

/** Obsidian base with cached soft colour glows so scrolling never reallocates gradient shaders. */
fun Modifier.glassBackground(): Modifier = this
    .background(RelayColors.Obsidian)
    .drawWithCache {
        if (size.minDimension <= 0f) {
            return@drawWithCache onDrawBehind {}
        }
        val c1 = Offset(size.width * 0.05f, 0f)
        val r1 = size.maxDimension * 0.4f
        val b1 = Brush.radialGradient(listOf(Color(0x1FF5A623), Color.Transparent), c1, r1)

        val c2 = Offset(size.width, size.height * 0.35f)
        val r2 = size.maxDimension * 0.5f
        val b2 = Brush.radialGradient(listOf(Color(0x1F3B82F6), Color.Transparent), c2, r2)

        val c3 = Offset(size.width * 0.1f, size.height)
        val r3 = size.maxDimension * 0.45f
        val b3 = Brush.radialGradient(listOf(Color(0x1A6366F1), Color.Transparent), c3, r3)

        onDrawBehind {
            drawCircle(brush = b1, radius = r1, center = c1)
            drawCircle(brush = b2, radius = r2, center = c2)
            drawCircle(brush = b3, radius = r3, center = c3)
        }
    }
