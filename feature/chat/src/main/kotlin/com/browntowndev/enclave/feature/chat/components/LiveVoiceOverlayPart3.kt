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
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import kotlin.math.sin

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

internal fun modulateBarVolume(
    volume: Float,
    barIndex: Int,
    wavePhase: Int,
): Float {
    val wobble = sin(barIndex * 0.9f + wavePhase * 0.32f)
    val multiplier = 0.55f + ((wobble + 1f) * 0.225f)
    return (volume * multiplier).coerceIn(0f, 1f)
}

internal const val LIVE_VOICE_LEVEL_GAIN = 8f
internal const val WAVE_SAMPLE_INTERVAL_MS = 50L
internal const val WAVE_HISTORY_SIZE = 100
internal const val LEVEL_SMOOTHING_ALPHA = 0.55f
internal const val ORB_PULSE_ANIMATION_MS = 80
internal const val ORB_SPEAKING_ANIMATION_MS = 45
internal const val ORB_OUTER_SIZE_DP = 120
internal const val ORB_INNER_MIN_DP = 40
internal const val ORB_INNER_RANGE_DP = 48
internal const val ORB_INNER_MAX_DP = ORB_INNER_MIN_DP + ORB_INNER_RANGE_DP
internal const val ORB_RING_ALPHA = 0.22f
internal const val ORB_INNER_ALPHA = 0.9f
internal const val SILENCE_ORB_PULSE = 0.04f
internal const val MIN_LISTENING_ORB_PULSE = 0.1f
internal const val CONNECTING_ORB_PULSE_INITIAL_VALUE = 0.25f
internal const val CONNECTING_ORB_PULSE_TARGET_VALUE = 0.85f
internal const val CONNECTING_ORB_PULSE_DURATION_MS = 900
internal const val IDLE_WAVE_LEVEL = 0.04f
internal const val IDLE_WAVE_PULSE_TARGET_VALUE = 0.14f
internal const val IDLE_WAVE_PULSE_DURATION_MS = 700
internal const val CAPTION_CARD_SPACING_DP = 12
internal const val CAPTION_TO_CONTROLS_GAP_DP = 20
internal const val CONTENT_SECTION_SPACING_DP = 20
internal const val USER_CAPTION_MAX_LINES = 3

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Listening",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
internal fun LiveVoiceOverlayListeningPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.Listening(
                    userCaption = "Turn on the lights",
                    assistantCaption = "",
                    isMuted = false,
                    micLevel = 0.6f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}
