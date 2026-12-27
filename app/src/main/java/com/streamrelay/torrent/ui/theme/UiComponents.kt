package com.streamrelay.torrent.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import androidx.compose.foundation.border

/** Borderless tonal input field — zero solid outline strokes. */
@Composable
fun RelayTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
    isPill: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    containerColor: Color = RelayColors.SurfaceHigh
) {
    val shape = if (isPill) CircleShape else RoundedCornerShape(16.dp)
    TextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                text = placeholder,
                color = RelayColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        singleLine = singleLine,
        maxLines = maxLines,
        shape = shape,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = containerColor,
            unfocusedContainerColor = containerColor,
            disabledContainerColor = containerColor.copy(alpha = containerColor.alpha * 0.5f),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = RelayColors.Amber,
            focusedTextColor = RelayColors.TextPrimary,
            unfocusedTextColor = RelayColors.TextPrimary
        ),
        modifier = modifier
    )
}

/** Borderless tonal pill chip with smooth selected-state color transition. */
@Composable
fun RelayPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
    selectedContainer: Color = RelayColors.Amber,
    selectedContent: Color = RelayColors.OnAmber,
    unselectedContainer: Color = RelayColors.SurfaceCard,
    unselectedContent: Color = RelayColors.TextSecondary
) {
    val bg by animateColorAsState(
        targetValue = if (selected) selectedContainer else unselectedContainer,
        label = "chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) selectedContent else unselectedContent,
        label = "chip_fg"
    )
    Surface(
        color = bg,
        contentColor = fg,
        shape = CircleShape,
        border = if (selected) null else GlassBorder,
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(
                start = 14.dp,
                end = if (trailingContent != null) 8.dp else 14.dp,
                top = 8.dp,
                bottom = 8.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            trailingContent?.invoke()
        }
    }
}

/** Soft borderless tinted capsule badge for metadata (e.g. M4B, 128 Kbps, status). */
@Composable
fun RelayBadgePill(
    text: String,
    containerColor: Color = RelayColors.SurfaceHighest,
    contentColor: Color = RelayColors.TextSecondary,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = CircleShape,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

/** Smooth rounded linear progress bar without M3 Expressive stop dots or gaps. */
@Composable
fun RelayProgressBar(
    progress: Float,
    color: Color = RelayColors.Amber,
    trackColor: Color = RelayColors.SurfaceHighest,
    height: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clamped.coerceAtLeast(0.015f))
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(color.copy(alpha = 0.85f), color)
                        )
                    )
            )
        }
    }
}

/** Rounded poster/cover art with sized Coil decoding and tonal obsidian placeholder. */
@Composable
fun CoverImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    iconSize: Dp = 28.dp,
    decodeSizePx: Int = 420,
    showBorder: Boolean = true
) {
    val shape = androidx.compose.runtime.remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val imageModel = androidx.compose.runtime.remember(url, decodeSizePx) {
        if (url.isNullOrBlank()) {
            null
        } else {
            coil3.request.ImageRequest.Builder(context)
                .data(url)
                .size(decodeSizePx, decodeSizePx)
                .precision(coil3.size.Precision.INEXACT)
                .build()
        }
    }
    val baseModifier = modifier
        .clip(shape)
        .let { if (showBorder) it.border(GlassBorder, shape) else it }
        .background(RelayColors.SurfaceCard)

    Box(
        modifier = baseModifier,
        contentAlignment = Alignment.Center
    ) {
        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Headphones,
                contentDescription = null,
                tint = RelayColors.TextTertiary,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/** Small drag-handle bar for borderless modal bottom sheets. */
@Composable
fun SheetDragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(top = 12.dp, bottom = 8.dp)
            .size(width = 40.dp, height = 4.dp)
            .clip(CircleShape)
            .background(RelayColors.SurfaceHighest)
    )
}
