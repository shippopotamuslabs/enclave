package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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
        modifier = modifier.padding(top = 8.dp, bottom = 8.dp),
    ) {
        ChatStatusLabel(text = "Loading $modelDisplayName engine...")
    }
}
