package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * One queued (not yet delivered) steer at the bottom of the chat (ENC-1355):
 * a translucent accent bubble with a dashed accent border, a QUEUED chip
 * row beneath it, and the bubble itself as the edit tap target. The editing
 * bubble swaps the dashed border for a solid accent ring. There is no
 * remove control here; removal lives in the composer edit action row.
 *
 * Colors come from the theme spec accent role: a 35% fill under the bubble
 * text, the full accent as the border, a 15% pill fill under the chip, and
 * an accent dot before a textPrimary chip label so the label stays legible
 * in both modes.
 */
@Composable
internal fun QueuedSteerBubble(
    text: String,
    position: Int,
    isEditing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(horizontalAlignment = Alignment.End) {
            QueuedSteerBubbleBox(text = text, isEditing = isEditing, onClick = onClick)
            QueuedSteerChipRow(position = position)
        }
    }
}

@Composable
private fun QueuedSteerBubbleBox(
    text: String,
    isEditing: Boolean,
    onClick: () -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    val accent = spec.colors.accent
    val shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.largeCorner)
    val cornerRadius = EnclaveThemeAccessor.shapes.largeCorner
    val borderWidth = if (isEditing) 2.dp else 1.dp
    Box(
        modifier =
            Modifier
                .fillMaxWidth(fraction = 0.78f)
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(accent.copy(alpha = 0.35f))
                .clickable(onClickLabel = "Edit queued steer", onClick = onClick)
                .drawBehind {
                    val strokePx = borderWidth.toPx()
                    val radiusPx = cornerRadius.toPx()
                    val pathEffect =
                        if (isEditing) {
                            null
                        } else {
                            PathEffect.dashPathEffect(
                                floatArrayOf(8.dp.toPx(), 6.dp.toPx()),
                                phase = 0f,
                            )
                        }
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(strokePx / 2f, strokePx / 2f),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx, pathEffect = pathEffect),
                    )
                }.padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = spec.typography.bodyLarge,
            color = spec.colors.textPrimary,
        )
    }
}

@Composable
private fun QueuedSteerChipRow(position: Int) {
    val spec = EnclaveThemeAccessor.spec
    val colors = spec.colors
    val accent = colors.accent
    Row(
        modifier = Modifier.padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .clip(EnclaveThemeAccessor.shapes.pillShape)
                    .background(accent.copy(alpha = 0.15f))
                    .border(1.dp, accent.copy(alpha = 0.5f), EnclaveThemeAccessor.shapes.pillShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "●",
                style = spec.typography.labelSmall,
                color = accent,
            )
            Text(
                text = "QUEUED · $position",
                style = spec.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        Icon(
            imageVector = Icons.Filled.Edit,
            contentDescription = null,
            tint = colors.textMuted,
            modifier =
                Modifier
                    .padding(start = 6.dp)
                    .size(14.dp),
        )
    }
}

@Preview(showBackground = true)
@Composable
internal fun QueuedSteerBubbleLightPreview() {
    EnclaveTheme(darkTheme = false) {
        Column(modifier = Modifier.padding(16.dp)) {
            QueuedSteerBubble(
                text = "Stop — use the coding environment for this, not the document builder",
                position = 1,
                isEditing = false,
                onClick = {},
            )
            QueuedSteerBubble(
                text = "Use the python-documents-data environment",
                position = 2,
                isEditing = true,
                onClick = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
internal fun QueuedSteerBubbleDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        Column(modifier = Modifier.padding(16.dp)) {
            QueuedSteerBubble(
                text = "Stop — use the coding environment for this, not the document builder",
                position = 1,
                isEditing = false,
                onClick = {},
            )
            QueuedSteerBubble(
                text = "Use the python-documents-data environment",
                position = 2,
                isEditing = true,
                onClick = {},
            )
        }
    }
}
