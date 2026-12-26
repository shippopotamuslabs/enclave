package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Shared borderless Tonal container fill for selectable cards
 * ([EnclaveSelectionCard], [EnclaveChevronCard]). Uses `primaryContainer`
 * at 22% over the sheet surface so selected rows separate clearly from
 * unselected `surface` rows (1.37:1 in both modes) while keeping muted
 * secondary copy above WCAG AA contrast (5.14:1 dark / 6.28:1 light).
 */
@Composable
internal fun enclaveSelectableCardContainerColor(isSelected: Boolean): Color =
    if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.surface
    }

/** Passive trailing check indicator paired with parent card `selected` semantics. */
@Composable
internal fun EnclaveSelectedCheckIcon(modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.Filled.CheckCircle,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.size(20.dp),
    )
}

/**
 * Selectable preset/option row on the Material 3 [Card] primitive
 * (ENC-1068, ENC-1142): spec panel (medium) shape, borderless filled
 * treatment per UI_DESIGN_SPEC §2 — selection reads from the shared
 * tonal container tint ([enclaveSelectableCardContainerColor]) plus a
 * trailing check indicator ([EnclaveSelectedCheckIcon]), with no border.
 * The card carries `selected` semantics alongside the button role
 * `Card(onClick)` provides. Always clickable, as before.
 */
@Composable
fun EnclaveSelectionCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    isSelected: Boolean = false,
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (isSelected) {
                EnclaveSelectedCheckIcon()
            }
        }
    }
}
