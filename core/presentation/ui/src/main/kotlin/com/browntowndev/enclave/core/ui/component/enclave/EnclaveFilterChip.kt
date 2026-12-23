package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Filter/toggle chip on the Material 3 [FilterChip] primitive (ENC-1068):
 * spec small shape (the menus/chips role in UI_DESIGN_SPEC §2), the former
 * selected `primary`/`onPrimary` and unselected
 * `surfaceVariant`/`onSurfaceVariant` pairs fed through
 * [FilterChipDefaults.filterChipColors], borderless (the former spec border
 * never drew under the Tonal borderless policy), and Material state layers
 * in place of the press morph. The selected check mark rides the
 * leading-icon slot (18dp per the gospel chip spec), tinted with the
 * selected content color; [showClearIconWhenSelected] swaps in the clear
 * glyph instead. Label styling is unchanged (`labelMedium`, bold
 * while selected). The chip has no enabled state, as before. Layout
 * height stays at the shipped 32dp: the exact-height modifier suppresses
 * the primitive's 48dp minimum-interactive expansion (the ENC-1062
 * dense-tile precedent), so chip rows keep their shipped metrics and the
 * touch target stays at the shipped 32dp.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnclaveFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showClearIconWhenSelected: Boolean = false,
) {
    val contentColor =
        if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    val leadingIcon: (@Composable () -> Unit)? =
        if (!selected) {
            null
        } else if (showClearIconWhenSelected) {
            {
                Icon(
                    imageVector = Icons.Default.Clear,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier.height(32.dp),
        leadingIcon = leadingIcon,
        shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner),
        colors =
            FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                selectedContainerColor = MaterialTheme.colorScheme.primary,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
            ),
        border = BorderStroke(width = 0.dp, color = Color.Transparent),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
            )
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun EnclaveFilterChipPreview() {
    EnclaveTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
            EnclaveFilterChip(label = "A-Z", selected = true, onClick = {})
            EnclaveFilterChip(label = "Price", selected = false, onClick = {})
            EnclaveFilterChip(
                label = "Top K",
                selected = true,
                onClick = {},
                showClearIconWhenSelected = true,
            )
        }
    }
}
