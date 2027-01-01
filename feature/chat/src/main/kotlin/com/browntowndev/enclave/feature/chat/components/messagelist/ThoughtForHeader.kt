package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.components.ChatStatusChevron
import com.browntowndev.enclave.feature.chat.components.ChatStatusRow
import com.browntowndev.enclave.feature.chat.mapping.formatTurnActivityDuration

@Composable
internal fun ThoughtForHeader(
    modifier: Modifier = Modifier,
    durationText: String,
    isExpanded: Boolean = false,
    onViewFullThinking: () -> Unit,
) {
    ChatStatusRow(
        modifier =
            modifier
                .padding(bottom = 8.dp)
                .clickable { onViewFullThinking() },
        verticalPadding = 0.dp,
        leading = {
            Box(
                modifier = Modifier.size(46.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.lightbulb),
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
    ) {

        Text(
            text = "Thought for $durationText",
            style =
                EnclaveThemeAccessor.spec.typography.chatIndicator,
            color = EnclaveThemeAccessor.colors.textMuted,
        )

        Spacer(Modifier.width(6.dp))
        ChatStatusChevron(
            isExpanded = isExpanded,
            contentDescription = if (isExpanded) "Collapse details" else "Expand details",
        )
    }
}

/** Delegates to the one canonical duration formatter in the mapping layer (ENC-1446). */
internal fun formatThinkingDuration(seconds: Int): String = formatTurnActivityDuration(seconds.toLong())
