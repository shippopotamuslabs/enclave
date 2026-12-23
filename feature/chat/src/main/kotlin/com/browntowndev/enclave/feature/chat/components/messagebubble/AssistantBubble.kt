package com.browntowndev.enclave.feature.chat.components.messagebubble

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun ExpandableTruncatableMessageText(
    text: String,
    color: Color = EnclaveThemeAccessor.colors.textPrimary,
) {
    var isExpanded by remember(text) { mutableStateOf(false) }
    var isTruncatable by remember(text) { mutableStateOf(false) }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                ),
    ) {
        ExpandableMessageBodyText(
            text = text,
            color = color,
            isExpanded = isExpanded,
            isTruncatable = isTruncatable,
            onTruncatedChange = { truncated ->
                if (truncated != isTruncatable) {
                    isTruncatable = truncated
                }
            },
        )
        if (isTruncatable) {
            TruncationToggleButton(
                isExpanded = isExpanded,
                onToggle = { isExpanded = !isExpanded },
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .zIndex(1f),
            )
        }
    }
}

@Composable
private fun ExpandableMessageBodyText(
    text: String,
    color: Color,
    isExpanded: Boolean,
    isTruncatable: Boolean,
    onTruncatedChange: (Boolean) -> Unit,
) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
        color = color,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(end = if (isTruncatable) 40.dp else 0.dp),
        maxLines = if (isExpanded) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout ->
            if (!isExpanded) {
                onTruncatedChange(layout.didOverflowHeight)
            }
        },
    )
}

@Composable
private fun TruncationToggleButton(
    isExpanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveSecondaryIconButton(
        onClick = onToggle,
        icon =
            if (isExpanded) {
                Icons.Default.KeyboardArrowUp
            } else {
                Icons.Default.KeyboardArrowDown
            },
        contentDescription =
            if (isExpanded) {
                "Collapse message"
            } else {
                "Expand message"
            },
        modifier = modifier,
        size = 40.dp,
        iconTint = EnclaveThemeAccessor.colors.textMuted,
    )
}
