package com.browntowndev.enclave.feature.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Processing indicator shown during PROCESSING state (generating text without thinking).
 * Shows a gray shimmer "Processing..." text with animated orb.
 */
@Composable
fun ProcessingIndicator(
    modifier: Modifier = Modifier,
) {
    ChatStatusRow(
        modifier = modifier,
    ) {
        ChatStatusLabel(text = "Processing", modifier = Modifier.weight(1f))
    }
}
