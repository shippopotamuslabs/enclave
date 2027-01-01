package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.DataCollectionChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.component.enclave.ProvidersDownChip
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private const val CATEGORY_CHIP_BG_ALPHA = 0.14f
private const val TRENDING_ICON_INLINE_ID = "trending"

@Composable
internal fun EnabledModelRow(
    model: EnabledModelUi,
    onCheckedChange: (Boolean) -> Unit,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).padding(
                    start = ShippopotamusSpacing.s16,
                    end = if (onClick != null) ShippopotamusSpacing.s12 else ShippopotamusSpacing.s16,
                    top = ShippopotamusSpacing.s12,
                    bottom = ShippopotamusSpacing.s12,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        model.trendingRank?.let { rank ->
            Text(
                text = "$rank",
                style = EnclaveThemeAccessor.spec.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = EnclaveThemeAccessor.colors.accent,
                modifier = Modifier.width(24.dp),
            )
        }
        EnabledModelRowBody(
            model = model,
            onClick = onClick,
            modifier = Modifier.weight(1f),
        )
        EnabledModelRowTrailing(
            isEnabled = model.isEnabled,
            isToggleDisabled = model.isToggleDisabled,
            onCheckedChange = onCheckedChange,
            showChevron = onClick != null,
        )
    }
}

@Composable
private fun EnabledModelRowBody(
    model: EnabledModelUi,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
    ) {
        val isTrending = model.trendingRank != null
        val titleStyle = EnclaveThemeAccessor.spec.typography.titleMedium
        val titleText =
            buildAnnotatedString {
                append(model.displayName)
                if (isTrending) {
                    append("\u00A0")
                    appendInlineContent(id = TRENDING_ICON_INLINE_ID, alternateText = "Trending")
                }
            }
        Text(
            text = titleText,
            inlineContent = trendingInlineContent(isTrending, titleStyle.fontSize),
            style = titleStyle,
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val detailLines =
            listOfNotNull(
                model.lab.takeIf { it.isNotEmpty() },
                model.priceLabel.takeIf { it.isNotEmpty() },
                model.contextLabel.takeIf { it.isNotEmpty() },
                // Multi-task media rows carry the beyond-chip tasks here;
                // they differ from the chip label, so they stay visible.
                model.capabilityLabel.takeIf {
                    it.isNotEmpty() && (model.categoryLabel.isEmpty() || it != model.categoryLabel)
                },
                model.assignedSlotLabels.takeIf { it.isNotEmpty() }?.let { slots ->
                    "Assigned to ${slots.joinToString()}"
                },
            )
        ModelDetailLines(detailLines)
        if (model.categoryLabel.isNotEmpty()) {
            MediaCategoryChip(label = model.categoryLabel)
        }
        if (model.allProvidersDown) {
            ProvidersDownChip()
        }
        if (model.requiresDataCollection) {
            DataCollectionChip()
        }
    }
}

@Composable
private fun EnabledModelRowTrailing(
    isEnabled: Boolean,
    isToggleDisabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showChevron: Boolean,
) {
    EnclaveSwitch(checked = isEnabled, onCheckedChange = onCheckedChange, enabled = !isToggleDisabled)
    if (showChevron) {
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s4))
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun trendingInlineContent(
    isTrending: Boolean,
    iconSize: androidx.compose.ui.unit.TextUnit,
): Map<String, InlineTextContent> =
    if (!isTrending) {
        emptyMap()
    } else {
        mapOf(
            TRENDING_ICON_INLINE_ID to
                InlineTextContent(
                    Placeholder(
                        width = iconSize,
                        height = iconSize,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                        contentDescription = "Trending",
                        tint = EnclaveThemeAccessor.colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                },
        )
    }

@Composable
private fun MediaCategoryChip(label: String) {
    Text(
        text = label,
        style = EnclaveThemeAccessor.spec.typography.labelSmall,
        color = EnclaveThemeAccessor.colors.textPrimary,
        modifier =
            Modifier
                .padding(top = ShippopotamusSpacing.s4)
                .clip(EnclaveThemeAccessor.shapes.pillShape)
                .background(EnclaveThemeAccessor.colors.accent.copy(alpha = CATEGORY_CHIP_BG_ALPHA))
                .padding(horizontal = ShippopotamusSpacing.s8, vertical = ShippopotamusSpacing.s4),
    )
}
