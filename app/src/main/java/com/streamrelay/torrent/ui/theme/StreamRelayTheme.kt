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
 * StreamRelay palette matching the Vyse reference screenshots:
 * Deep carbon/obsidian background, soft charcoal cards, champagne gold accent,
 * and quiet hairline borders.
 */
object RelayColors {
    val Obsidian = Color(0xFF0A0A0C)
    val SurfaceBase = Color(0xFF131317)
    val SurfaceLow = Color(0xFF141418)
    val SurfaceCard = Color(0xFF17171D)
    val SurfaceHigh = Color(0xFF202028)
    val SurfaceHighest = Color(0xFF2A2A34)

    val Amber = Color(0xFFD4AF6A)
    val AmberBright = Color(0xFFE0C07F)
    val AmberSoft = Color(0x2CD4AF6A)
    val OnAmber = Color(0xFF1C1406)

    val Cyan = Color(0xFF5FA8D3)
    val CyanSoft = Color(0x245FA8D3)

    val Emerald = Color(0xFF4FB286)
    val EmeraldSoft = Color(0x244FB286)

    val Coral = Color(0xFFE06C65)
    val CoralSoft = Color(0x24E06C65)

    val FloatingSurface = Color(0xFF18181E)
    val FloatingHairline = Color(0x14FFFFFF)

    val TextPrimary = Color(0xFFF2EFE9)
    val TextSecondary = Color(0xFFA8A39B)
    val TextTertiary = Color(0xFF74706A)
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
    surfaceVariant = Color(0xFF202028),
    onSurfaceVariant = RelayColors.TextSecondary,
    surfaceContainerLowest = RelayColors.Obsidian,
    surfaceContainerLow = RelayColors.SurfaceLow,
    surfaceContainer = RelayColors.SurfaceCard,
    surfaceContainerHigh = RelayColors.SurfaceHigh,
    surfaceContainerHighest = RelayColors.SurfaceHighest,
    error = RelayColors.Coral,
    onError = Color(0xFF2A0909),
    errorContainer = RelayColors.CoralSoft,
    onErrorContainer = RelayColors.Coral,
    outline = Color(0x14FFFFFF),
    outlineVariant = Color(0x0DFFFFFF),
    scrim = Color(0xA6000000)
)

private val StreamRelayTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = (-0.1).sp
    ),
    titleMedium = TextStyle(
        fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium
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
        letterSpacing = 0.15.sp
    )
)

/** Apply tabular lining numerals so ticking timestamps, speeds, and sizes never jitter horizontally. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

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
