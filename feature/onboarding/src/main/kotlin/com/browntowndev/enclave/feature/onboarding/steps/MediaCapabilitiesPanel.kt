@file:Suppress("MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MusicNote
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
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private data class MediaCapabilityRow(
    val icon: ImageVector,
    val title: String,
    val description: String,
    val overrideLabel: String?,
    val onClick: () -> Unit,
)

/**
 * Capability rows on one spec panel (ENC-1376, ENC-1375 value-card
 * precedent): filled borderless surface at the gospel extraLarge corner,
 * rows divided inside it, each row tap opening its configure flow.
 */
@Composable
internal fun MediaCapabilitiesPanel(
    ttsOverrideLabel: String?,
    imageVideoOverrideLabel: String?,
    musicOverrideLabel: String?,
    onShowTtsConfigure: () -> Unit,
    onSelectMediaCapability: (MediaCapabilityUi) -> Unit,
) {
    val rows =
        listOf(
            MediaCapabilityRow(
                icon = Icons.AutoMirrored.Outlined.VolumeUp,
                title = "Text-to-Speech",
                description = "Enclave reads messages and replies aloud.",
                overrideLabel = ttsOverrideLabel,
                onClick = onShowTtsConfigure,
            ),
            MediaCapabilityRow(
                icon = Icons.Outlined.Image,
                title = "Image & Video Generation",
                description = "Create images and video clips inside your chats.",
                overrideLabel = imageVideoOverrideLabel,
                onClick = { onSelectMediaCapability(MediaCapabilityUi.IMAGE) },
            ),
            MediaCapabilityRow(
                icon = Icons.Outlined.MusicNote,
                title = "Music Generation",
                description = "Generate music tracks from a text prompt.",
                overrideLabel = musicOverrideLabel,
                onClick = { onSelectMediaCapability(MediaCapabilityUi.MUSIC) },
            ),
        )
    val colors = EnclaveThemeAccessor.colors
    val rowPadding = ShippopotamusSpacing.s16
    val dividerStartInset = rowPadding + EnclaveThemeAccessor.iconTileSize + rowPadding
    val chipShape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner)
    val cardShape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraLargeCorner)

    EnclavePanel(shape = cardShape) {
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                EnclaveDivider(
                    color = colors.borderSubtle.copy(alpha = 0.60f),
                    modifier = Modifier.padding(start = dividerStartInset),
                )
            }
            MediaCapabilityRowContent(row = row, chipShape = chipShape, rowPadding = rowPadding)
        }
    }
}

@Composable
private fun MediaCapabilityRowContent(
    row: MediaCapabilityRow,
    chipShape: RoundedCornerShape,
    rowPadding: Dp,
) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = row.onClick)
                .padding(rowPadding),
        verticalAlignment = Alignment.CenterVertically,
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
                imageVector = row.icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colors.accent,
            )
        }
        Spacer(modifier = Modifier.size(rowPadding))
        Column(modifier = Modifier.weight(1f)) {
            // ENC-1376: mockup 15sp/13sp snap to the gospel type steps
            // (titleSmall/bodySmall, the ENC-1375 value-row pairing); raw
            // sp literals are forbidden in features (ENC-782).
            Text(
                text = row.title,
                style = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
            )
            Spacer(modifier = Modifier.size(ShippopotamusSpacing.s4))
            Text(
                text = row.description,
                style = typography.bodySmall,
                color = colors.textMuted,
            )
        }
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s12))
        MediaRowState(overrideLabel = row.overrideLabel)
    }
}

// ENC-1376: an overridden row names its key behind an accent check; any
// other row reads as Included on the entitled Enclave Cloud baseline. The
// override badge pairs textPrimary on the solid accentMuted fill (4.5:1+
// in both modes, pinned in ShippopotamusTokensTest); the check icon stays
// the accent cue.
@Composable
private fun MediaRowState(overrideLabel: String?) {
    val colors = EnclaveThemeAccessor.colors
    val isOverride = overrideLabel != null
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (isOverride) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(ShippopotamusSpacing.s4))
        }
        EnclaveBadge(
            label = overrideLabel ?: "Included",
            containerColor = if (isOverride) colors.accentMuted else colors.surfaceSunken,
            contentColor = if (isOverride) colors.textPrimary else colors.textMuted,
            shape = EnclaveThemeAccessor.shapes.pillShape,
            contentPadding =
                PaddingValues(
                    horizontal = ShippopotamusSpacing.s8,
                    vertical = ShippopotamusSpacing.s4,
                ),
            maxLines = 1,
        )
    }
}
