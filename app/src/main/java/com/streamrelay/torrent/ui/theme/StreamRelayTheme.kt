package com.streamrelay.torrent.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * StreamRelay Obsidian + Warm Amber palette, frosted glass edition.
 * Surfaces are translucent white tints over [glassBackground], edged with [GlassBorder].
 */
object RelayColors {
    val Obsidian = Color(0xFF0B0C10)
    val SurfaceBase = Color(0xFF0F1117)
    val SurfaceLow = Color(0xF2141824)
    val SurfaceCard = Color(0x14FFFFFF)
    val SurfaceHigh = Color(0x1FFFFFFF)
    val SurfaceHighest = Color(0x2EFFFFFF)

    val Amber = Color(0xFFF5A623)
    val AmberSoft = Color(0x2EF5A623)
    val OnAmber = Color(0xFF1C1200)

    val Cyan = Color(0xFF38BDF8)
    val CyanSoft = Color(0x2638BDF8)

    val Emerald = Color(0xFF34D399)
    val EmeraldSoft = Color(0x2634D399)

    val Coral = Color(0xFFF87171)
    val CoralSoft = Color(0x26F87171)

    val TextPrimary = Color(0xFFF3F4F6)
    val TextSecondary = Color(0xFFB4BBCA)
    val TextTertiary = Color(0xFF8089A0)
}

private val StreamRelayColorScheme = darkColorScheme(
    primary = RelayColors.Amber,
    onPrimary = RelayColors.OnAmber,
    primaryContainer = RelayColors.AmberSoft,
    onPrimaryContainer = RelayColors.Amber,
    secondary = RelayColors.Cyan,
    onSecondary = Color(0xFF001C28),
    secondaryContainer = RelayColors.CyanSoft,
    onSecondaryContainer = RelayColors.Cyan,
    tertiary = RelayColors.Emerald,
    onTertiary = Color(0xFF002116),
    tertiaryContainer = RelayColors.EmeraldSoft,
    onTertiaryContainer = RelayColors.Emerald,
    background = RelayColors.Obsidian,
    onBackground = RelayColors.TextPrimary,
    surface = RelayColors.SurfaceBase,
    onSurface = RelayColors.TextPrimary,
    surfaceVariant = Color(0xFF222633),
    onSurfaceVariant = RelayColors.TextSecondary,
    surfaceContainerLowest = RelayColors.Obsidian,
    surfaceContainerLow = Color(0xFF14161E),
    surfaceContainer = Color(0xFF191C26),
    surfaceContainerHigh = Color(0xFF222633),
    surfaceContainerHighest = Color(0xFF2B3040),
    error = RelayColors.Coral,
    onError = Color(0xFF2A0909),
    errorContainer = RelayColors.CoralSoft,
    onErrorContainer = RelayColors.Coral,
    outline = Color.Transparent,
    outlineVariant = Color.Transparent,
    scrim = Color(0x99000000)
)

private val StreamRelayTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 17.5.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp
    )
)

private val StreamRelayShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun StreamRelayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StreamRelayColorScheme,
        typography = StreamRelayTypography,
        shapes = StreamRelayShapes
    ) {
        // Without this, text on translucent surfaces falls back to black.
        CompositionLocalProvider(LocalContentColor provides RelayColors.TextPrimary) {
            Box(
                modifier = Modifier
                    .background(RelayColors.Obsidian)
                    .blurBehindSheets(),
                propagateMinConstraints = true
            ) {
                content()
            }
        }
    }
}
