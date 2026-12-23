package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Grid selection mark (square tile, not a Material circular checkbox):
 * a plain spec-shaped fill with no toggle semantics of its own — every
 * production parent owns selection through its own clickable surface, so
 * the mark stays a passive indicator (ENC-1068). The former surface
 * engine drew only this fill under the Tonal borderless, shadowless
 * policy; a plain [background] in the spec panel shape renders the same
 * pixels without the engine node.
 */
@Composable
fun EnclaveSelectionMark(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val backgroundColor =
        if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
        }

    Box(
        modifier =
            modifier
                .size(28.dp)
                .semantics {
                    contentDescription = if (selected) "Selected" else "Not selected"
                }.background(backgroundColor, EnclaveThemeAccessor.shapes.panel),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF333333)
@Composable
private fun EnclaveSelectionMarkPreview() {
    EnclaveTheme {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            EnclaveSelectionMark(selected = false)
            EnclaveSelectionMark(selected = true)
        }
    }
}
