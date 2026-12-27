package com.streamrelay.torrent.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** How many sheets are on screen; the app behind them is blurred while this is above zero. */
private var openSheetCount by mutableIntStateOf(0)

private val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Blurs the screen behind an open [RelayBottomSheet] (Android 12 and newer). */
fun Modifier.blurBehindSheets(): Modifier =
    if (canBlur && openSheetCount > 0) blur(24.dp) else this

/** Frosted bottom sheet. Before Android 12 there is no blur, so the pane is fully opaque. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelayBottomSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    DisposableEffect(Unit) {
        openSheetCount++
        onDispose { openSheetCount-- }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (canBlur) RelayColors.SurfaceLow else RelayColors.SurfaceLow.copy(alpha = 1f),
        // The translucent colour is not in the Material scheme, so text colour must be set here.
        contentColor = RelayColors.TextPrimary,
        dragHandle = { SheetDragHandle() }
    ) {
        Column(modifier = Modifier.fillMaxWidth().sheetGlow()) {
            content()
        }
    }
}

private fun Modifier.sheetGlow(): Modifier = drawWithCache {
    if (size.minDimension <= 0f) {
        return@drawWithCache onDrawBehind {}
    }
    // Each radius stops short of the top edge, so no seam shows under the drag handle.
    val c1 = Offset(0f, size.height * 0.4f)
    val r1 = minOf(size.width * 0.9f, c1.y)
    val b1 = Brush.radialGradient(listOf(Color(0x2EF5A623), Color.Transparent), c1, r1)

    val c2 = Offset(size.width, size.height * 0.75f)
    val r2 = minOf(size.width * 0.9f, c2.y)
    val b2 = Brush.radialGradient(listOf(Color(0x268B5CF6), Color.Transparent), c2, r2)

    onDrawBehind {
        drawRect(b1)
        drawRect(b2)
    }
}

/** Title row used above lists and grids. */
@Composable
fun RelaySectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(width = 4.dp, height = 18.dp).clip(CircleShape).background(RelayColors.Amber))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = RelayColors.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        trailing?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = RelayColors.TextTertiary)
        }
    }
}

/** Centered glass card for empty and error states. */
@Composable
fun RelayEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    tint: Color = RelayColors.Amber,
    action: (@Composable () -> Unit)? = null
) {
    Surface(
        color = RelayColors.SurfaceCard,
        border = GlassBorder,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(56.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = RelayColors.TextPrimary,
                textAlign = TextAlign.Center
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = RelayColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
            action?.let {
                Spacer(Modifier.height(2.dp))
                it()
            }
        }
    }
}
