package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Generating indicator for Council mode non-final steps.
 * Shows a shimmering "Generating..." text with the animated orb,
 * styled to match the Thinking indicator.
 */
@Composable
fun GeneratingIndicator(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(top = 8.dp, bottom = 8.dp).fillMaxWidth(),
    ) {
        ChatStatusRow {
            ChatStatusLabel(text = "Responding...")
        }
    }
}
