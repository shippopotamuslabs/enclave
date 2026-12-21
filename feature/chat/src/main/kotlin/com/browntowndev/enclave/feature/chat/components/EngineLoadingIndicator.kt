package com.browntowndev.enclave.feature.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Engine loading indicator shown during ENGINE_LOADING state.
 * Shows a gray shimmer "Loading [model] engine..." text with animated orb.
 */
@Composable
fun EngineLoadingIndicator(
    modelDisplayName: String,
    modifier: Modifier = Modifier,
) {
    ChatStatusRow(
        modifier = modifier,
    ) {
        ChatStatusLabel(text = "Loading $modelDisplayName engine...")
    }
}
