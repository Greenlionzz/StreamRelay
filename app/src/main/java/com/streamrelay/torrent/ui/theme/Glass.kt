package com.streamrelay.torrent.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Hairline edge that is brighter at the top, like light catching a pane of glass. */
val GlassBorder = BorderStroke(
    width = 1.dp,
    brush = Brush.verticalGradient(listOf(Color(0x38FFFFFF), Color(0x0DFFFFFF)))
)

/** Obsidian base with soft colour glows, so translucent surfaces have something to tint. */
fun Modifier.glassBackground(): Modifier = this
    .background(RelayColors.Obsidian)
    .drawBehind {
        if (size.minDimension <= 0f) return@drawBehind
        fun glow(color: Color, x: Float, y: Float, radius: Float) {
            val center = Offset(size.width * x, size.height * y)
            val r = size.maxDimension * radius
            drawCircle(
                brush = Brush.radialGradient(listOf(color, Color.Transparent), center, r),
                radius = r,
                center = center
            )
        }
        glow(Color(0x4DF5A623), 0.05f, 0.05f, 0.45f)
        glow(Color(0x3838BDF8), 1.0f, 0.42f, 0.5f)
        glow(Color(0x3D8B5CF6), 0.1f, 0.95f, 0.5f)
    }
