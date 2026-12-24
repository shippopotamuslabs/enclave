package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Selectable preset/option row on the Material 3 [Card] primitive
 * (ENC-1068): spec panel (medium) shape, borderless filled treatment per
 * UI_DESIGN_SPEC §2 — the selected `primary` border never drew under the
 * Tonal borderless policy, so selection reads from the container tint
 * alone (`primaryContainer` at 35% over the page surface). The primitive's
 * ripple/state layer replaces the former press surface. Selection
 * indication beyond the tint stays with the caller; the card itself
 * carries only the button role `Card(onClick)` provides. Always clickable,
 * as before.
 */
@Composable
fun EnclaveSelectionCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    isSelected: Boolean = false,
) {
    val backgroundColor =
        if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surface
        }

    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = EnclaveThemeAccessor.shapes.panel,
        colors =
            CardDefaults.cardColors(
                containerColor = backgroundColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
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
    }
}
