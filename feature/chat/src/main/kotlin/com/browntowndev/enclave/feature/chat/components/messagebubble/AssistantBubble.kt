package com.browntowndev.enclave.feature.chat.components.messagebubble

import android.content.ClipData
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
    val bodyStyle = EnclaveThemeAccessor.spec.typography.bodyLarge

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                ),
    ) {
        Text(
            text = text,
            style = bodyStyle,
            color = color,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(end = if (isTruncatable) 40.dp else 0.dp),
            maxLines = if (isExpanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                if (!isExpanded) {
                    val truncated = layout.didOverflowHeight
                    if (truncated != isTruncatable) {
                        isTruncatable = truncated
                    }
                }
            },
        )
        if (isTruncatable) {
            EnclaveSecondaryIconButton(
                onClick = { isExpanded = !isExpanded },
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
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .zIndex(1f),
                size = 40.dp,
                iconTint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

internal const val PLAIN_TEXT_CLIP_LABEL = "Enclave Response"

internal fun plainTextClipData(content: String): ClipData = ClipData.newPlainText(PLAIN_TEXT_CLIP_LABEL, content)
