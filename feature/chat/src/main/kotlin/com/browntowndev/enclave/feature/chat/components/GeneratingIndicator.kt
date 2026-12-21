package com.browntowndev.enclave.feature.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Generating indicator for Council mode non-final steps.
 * Shows a shimmering "Generating..." text with the animated orb,
 * styled to match the Thinking indicator.
 */
@Composable
fun GeneratingIndicator(modifier: Modifier = Modifier) {
    ChatStatusRow(modifier = modifier) {
        ChatStatusLabel(text = "Responding...")
    }
}
