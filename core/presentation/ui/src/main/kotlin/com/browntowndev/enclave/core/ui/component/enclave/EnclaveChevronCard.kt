package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Chevron navigation/selection row on the Material 3 [Card] primitive
 * (ENC-1068, ENC-1142): spec panel (medium) shape, borderless fill per
 * UI_DESIGN_SPEC §2. When [isSelected] is true, selection renders with
 * the shared tonal fill ([enclaveSelectableCardContainerColor]) plus a
 * trailing check indicator ([EnclaveSelectedCheckIcon]) before the
 * chevron — no border. Carries `selected` semantics alongside the button
 * role `Card(onClick)` provides. A `Card(onClick)` row (not a ListItem)
 * keeps the existing title/subtitle/footer/badge column and 16dp padding
 * pixel-identical; ListItem slots cannot host the badge row. Always
 * clickable, as before.
 */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveChevronCard(
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    subtitleTabularNumerals: Boolean = false,
    footer: String? = null,
    isMultimodal: Boolean = false,
    badges: List<String> = emptyList(),
    showProvidersDownChip: Boolean = false,
    showDataCollectionChip: Boolean = false,
    isSelected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics { selected = isSelected },
        shape = EnclaveThemeAccessor.shapes.panel,
        colors =
            CardDefaults.cardColors(
                containerColor = enclaveSelectableCardContainerColor(isSelected),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChevronCardTextColumn(
                title = title,
                subtitle = subtitle,
                subtitleTabularNumerals = subtitleTabularNumerals,
                footer = footer,
                isMultimodal = isMultimodal,
                badges = badges,
                showProvidersDownChip = showProvidersDownChip,
                showDataCollectionChip = showDataCollectionChip,
                isSelected = isSelected,
            )
            if (isSelected) {
                EnclaveSelectedCheckIcon()
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
private fun androidx.compose.foundation.layout.RowScope.ChevronCardTextColumn(
    title: String,
    subtitle: String?,
    footer: String?,
    isMultimodal: Boolean,
    badges: List<String> = emptyList(),
    showProvidersDownChip: Boolean = false,
    showDataCollectionChip: Boolean = false,
    isSelected: Boolean = false,
    subtitleTabularNumerals: Boolean = false,
) {
    Column(modifier = Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (isMultimodal) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.Visibility,
                    contentDescription = "Vision capable",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = chevronCardSubtitleStyle(subtitleTabularNumerals),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (badges.isNotEmpty() || showProvidersDownChip || showDataCollectionChip) {
            ChevronCardBadges(
                badges = badges,
                showProvidersDownChip = showProvidersDownChip,
                showDataCollectionChip = showDataCollectionChip,
            )
        }
        if (footer != null) {
            Text(
                text = footer,
                style = MaterialTheme.typography.labelSmall,
                color =
                    if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun chevronCardSubtitleStyle(tabularNumerals: Boolean) =
    if (tabularNumerals) {
        MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    } else {
        MaterialTheme.typography.bodySmall
    }

@Composable
private fun ChevronCardBadges(
    badges: List<String>,
    showProvidersDownChip: Boolean = false,
    showDataCollectionChip: Boolean = false,
) {
    Row(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showProvidersDownChip) {
            ProvidersDownChip()
        }
        if (showDataCollectionChip) {
            DataCollectionChip()
        }
        badges.forEach { badge ->
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .enclaveSurface(
                            backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                            borderColor = enclaveBorderColor(),
                            withShadow = false,
                            outlined = true,
                        ).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}
