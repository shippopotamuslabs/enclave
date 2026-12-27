package com.browntowndev.enclave.feature.chat.components.thinkingindicator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.feature.chat.components.ChatStatusChevron
import com.browntowndev.enclave.feature.chat.components.ChatStatusLabel
import com.browntowndev.enclave.feature.chat.components.ChatStatusRow

@Composable
fun ThinkingIndicator(
    elapsedSeconds: Int = 0,
    isExpanded: Boolean = false,
    onToggleDetails: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    ChatStatusRow(
        modifier = modifier.clickable { onToggleDetails() },
    ) {
        ThinkingIndicatorLabel(
            elapsedSeconds = elapsedSeconds,
            isExpanded = isExpanded,
        )
    }
}

@Composable
private fun ThinkingIndicatorLabel(
    elapsedSeconds: Int,
    isExpanded: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        val thinkingText =
            if (elapsedSeconds > 0) {
                "Thinking... • ${formatElapsedTime(elapsedSeconds)}"
            } else {
                "Thinking..."
            }

        ChatStatusLabel(text = thinkingText)

        Spacer(Modifier.width(6.dp))
        ChatStatusChevron(
            isExpanded = isExpanded,
            contentDescription = "Expand thinking details",
        )
    }
}

private fun formatElapsedTime(seconds: Int): String =
    when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    }
