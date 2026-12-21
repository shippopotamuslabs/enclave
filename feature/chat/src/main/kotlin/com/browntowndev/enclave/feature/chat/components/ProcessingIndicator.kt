package com.browntowndev.enclave.feature.chat.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi

/**
 * Processing indicator shown during PROCESSING state (generating text without thinking).
 * Shows a gray shimmer "Processing..." text with animated orb.
 */
@Composable
fun ProcessingIndicator(
    toolCallBanner: ToolCallBannerUi? = null,
    modifier: Modifier = Modifier,
) {
    ChatStatusRow(
        modifier = modifier,
    ) {
        AnimatedContent(
            targetState = toolCallBanner,
            modifier = Modifier.weight(1f),
            label = "processingIndicatorStatus",
        ) { banner ->
            if (banner != null) {
                ToolCallBannerContent(banner = banner)
            } else {
                ChatStatusLabel(text = "Processing")
            }
        }
    }
}
