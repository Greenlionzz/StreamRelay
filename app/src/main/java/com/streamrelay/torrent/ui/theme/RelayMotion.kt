package com.streamrelay.torrent.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared motion tokens following StreamRelay's calm, tactile hardware character.
 * One strong ease-out family for UI transitions; springs reserved for gestures and linked settle.
 */
object RelayMotion {
    /** Strong ease-out curve for entrances, state swaps, and feedback (never ease-in). */
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

    /** Strong ease-in-out curve for on-screen morphs and repositions. */
    val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

    /** Fast-start gentle-settle curve for sheets and drawers. */
    val DrawerCurve = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    // Durations: standard UI stays strictly under 300ms.
    const val PressMs = 120
    const val StateMs = 160
    const val TabSwapMs = 180
    const val ExitMs = 200
    const val OverlayEnterMs = 260

    /** Critically damped spring — zero overshoot for non-momentum settles. */
    fun <T> settleSpring() = spring<T>(
        dampingRatio = 1f,
        stiffness = Spring.StiffnessMedium
    )

    /** Lightly under-damped spring — reserved exclusively for momentum/flick gesture release. */
    fun <T> gestureSpring() = spring<T>(
        dampingRatio = 0.82f,
        stiffness = Spring.StiffnessMediumLow
    )
}

/**
 * Reads Android's system animator duration scale so reduced-motion users get gentle
 * opacity-only transitions instead of slides, scales, or springs.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
        scale <= 0.01f
    }
}

/**
 * Immediate pointer-down scale feedback (120ms ease-out).
 * Responds on touch-down instead of waiting for click release.
 */
fun Modifier.pressFeedback(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
    enabled: Boolean = true
): Modifier = composed {
    val reduced = rememberReducedMotion()
    val pressed by interactionSource.collectIsPressedAsState()
    val targetScale = if (enabled && pressed && !reduced) pressedScale else 1f
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(durationMillis = RelayMotion.PressMs, easing = RelayMotion.EaseOut),
        label = "press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Bottom padding needed by scrollable lists/grids so the last item scrolls cleanly
 * above the floating bottom navigation capsule and/or floating mini player overlay.
 */
val LocalFloatingBottomInset = compositionLocalOf<Dp> { 24.dp }
