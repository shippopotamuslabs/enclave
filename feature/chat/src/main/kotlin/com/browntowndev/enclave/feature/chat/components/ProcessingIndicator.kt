package com.browntowndev.enclave.feature.chat.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
        modifier = modifier.padding(top = 8.dp, bottom = 8.dp),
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
