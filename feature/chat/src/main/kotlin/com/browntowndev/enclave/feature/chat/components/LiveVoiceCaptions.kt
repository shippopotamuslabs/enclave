package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun LiveVoiceUserCaptionCard(
    text: String,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayText = text.ifBlank { "..." }
    var isTruncatable by remember { mutableStateOf(false) }
    val showChevron = isTruncatable || isExpanded

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = true,
                    shape = EnclaveThemeAccessor.shapes.panel,
                ).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UserCaptionHeader(
            showChevron = showChevron,
            isExpanded = isExpanded,
            onToggleExpanded = onToggleExpanded,
        )
        if (isExpanded) {
            ExpandedCaptionText(
                displayText = displayText,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
            )
        } else {
            CollapsedCaptionText(
                displayText = displayText,
                isExpanded = isExpanded,
                isTruncatable = isTruncatable,
                onTruncatableChange = { truncated ->
                    if (truncated != isTruncatable) {
                        isTruncatable = truncated
                    }
                },
            )
        }
    }
}

@Composable
internal fun UserCaptionHeader(
    showChevron: Boolean,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "You",
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.accent,
        )
        if (showChevron) {
            EnclaveSecondaryIconButton(
                onClick = onToggleExpanded,
                icon =
                    if (isExpanded) {
                        Icons.Default.KeyboardArrowUp
                    } else {
                        Icons.Default.KeyboardArrowDown
                    },
                contentDescription =
                    if (isExpanded) "Collapse caption" else "Expand caption",
                size = 40.dp,
                iconTint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Composable
internal fun ExpandedCaptionText(
    displayText: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
    ) {
        Text(
            text = displayText,
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
            textAlign = TextAlign.Start,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
        )
    }
}

@Composable
internal fun CollapsedCaptionText(
    displayText: String,
    isExpanded: Boolean,
    isTruncatable: Boolean,
    onTruncatableChange: (Boolean) -> Unit,
) {
    Text(
        text = displayText,
        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
        color = EnclaveThemeAccessor.colors.textPrimary,
        textAlign = TextAlign.Start,
        modifier = Modifier.fillMaxWidth(),
        maxLines = USER_CAPTION_MAX_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout ->
            if (!isExpanded) {
                val truncated = layout.lineCount >= USER_CAPTION_MAX_LINES
                if (truncated != isTruncatable) {
                    onTruncatableChange(truncated)
                }
            }
        },
    )
}

@Composable
internal fun LiveVoiceCaptionCard(
    label: String,
    text: String,
    modifier: Modifier = Modifier,
) {
    val displayText = text.ifBlank { "..." }
    val scrollState = rememberScrollState()

    LaunchedEffect(displayText) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = true,
                    shape = EnclaveThemeAccessor.shapes.panel,
                ).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.accent,
        )
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
        ) {
            Text(
                text = displayText,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
                textAlign = TextAlign.Start,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState),
            )
        }
    }
}

internal const val CAPTION_CARD_SPACING_DP = 12
internal const val CAPTION_TO_CONTROLS_GAP_DP = 20
internal const val CONTENT_SECTION_SPACING_DP = 20
internal const val USER_CAPTION_MAX_LINES = 3
