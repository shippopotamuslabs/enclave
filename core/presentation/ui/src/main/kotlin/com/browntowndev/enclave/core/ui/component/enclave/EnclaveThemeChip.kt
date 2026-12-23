package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Selectable label chip on the Material 3 [Card] primitive (ENC-1069):
 * spec small shape (the menus/chips role in UI_DESIGN_SPEC §2), the former
 * 52dp minimum height and 12dp vertical padding, and the selected
 * `primary`/`onPrimary` vs unselected `surface`/`onSurface` pairing fed
 * through [CardDefaults.cardColors] (borderless; the former selected border
 * and unselected shadow never drew under the Tonal policy). A card — not
 * the 32dp `FilterChip` primitive, whose visual height would shrink these
 * 52dp pickers — keeps the height and selected visuals pixel-identical; the
 * card's button role matches the former clickable box (selection reads from
 * the fill, as before).
 */
@Composable
fun EnclaveThemeChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val backgroundColor =
        if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface
        }
    val textColor =
        if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        }

    Card(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 52.dp),
        shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner),
        colors =
            CardDefaults.cardColors(
                containerColor = backgroundColor,
                contentColor = textColor,
            ),
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = textColor,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveThemeChipPreview() {
    EnclaveTheme {
        EnclaveThemeChip(text = "System", selected = true, onClick = {})
    }
}
