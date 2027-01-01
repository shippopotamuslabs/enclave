package com.browntowndev.enclave.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.theme.EnclaveColors
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private data class PaywallValueRow(
    val icon: ImageVector,
    val title: String,
    val description: String,
)

private val PaywallValueRows =
    listOf(
        PaywallValueRow(
            icon = Icons.Outlined.Cloud,
            title = "Cloud models, instantly",
            description = "Top models ready now.",
        ),
        PaywallValueRow(
            icon = Icons.Outlined.Code,
            title = "Coding environments",
            description = "Writes and runs real code for you.",
        ),
        PaywallValueRow(
            icon = Icons.Outlined.Image,
            title = "Image & video generation",
            description = "Pictures and clips from a prompt.",
        ),
        PaywallValueRow(
            icon = Icons.Outlined.Sync,
            title = "Synced everywhere",
            description = "Chats and Library on every device.",
        ),
    )

@Composable
internal fun PaywallValueCard() {
    val colors = EnclaveThemeAccessor.colors
    // Shared row-layout constants (ENC-1375 C8): one padding value drives
    // the row inset, the chip-to-text gap, and the divider start, so the
    // divider aligns to the text column structurally.
    val rowPadding = ShippopotamusSpacing.s16
    val dividerStartInset = rowPadding + EnclaveThemeAccessor.iconTileSize + rowPadding
    val chipShape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner)
    // Spec surface (ENC-1375 C5): filled panel, borderless per the tonal
    // policy; corner is the gospel extraLarge step (28dp) — the mockup
    // 24dp has no step on the gospel shape scale, so extraLarge is the
    // closest spec radius.
    val cardShape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraLargeCorner)

    EnclavePanel(shape = cardShape) {
        // Accent glow along the card's top edge (ENC-1375 mockup).
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(ShippopotamusSpacing.s1)
                    .background(colors.accent.copy(alpha = 0.45f)),
        )
        PaywallValueRows.forEachIndexed { index, row ->
            if (index > 0) {
                EnclaveDivider(
                    color = colors.borderSubtle.copy(alpha = 0.60f),
                    modifier = Modifier.padding(start = dividerStartInset),
                )
            }
            PaywallValueRowContent(
                row = row,
                colors = colors,
                chipShape = chipShape,
                rowPadding = rowPadding,
            )
        }
    }
}

@Composable
private fun PaywallValueRowContent(
    row: PaywallValueRow,
    colors: EnclaveColors,
    chipShape: RoundedCornerShape,
    rowPadding: Dp,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(rowPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PaywallValueIconChip(icon = row.icon, colors = colors, chipShape = chipShape)
        Spacer(modifier = Modifier.size(rowPadding))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style =
                    EnclaveThemeAccessor.spec.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                color = colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
            Text(
                text = row.description,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = colors.textMuted,
            )
        }
    }
}

@Composable
private fun PaywallValueIconChip(
    icon: ImageVector,
    colors: EnclaveColors,
    chipShape: RoundedCornerShape,
) {
    Box(
        modifier =
            Modifier
                .size(EnclaveThemeAccessor.iconTileSize)
                .clip(chipShape)
                .background(colors.accent.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = colors.accent,
        )
    }
}
