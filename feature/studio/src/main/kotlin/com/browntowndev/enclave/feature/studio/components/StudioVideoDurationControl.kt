package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.StudioVideoSettingsUi
import kotlin.math.roundToInt

private const val MAX_DURATION_PILL_OPTIONS = 6

@Composable
internal fun VideoDurationControl(
    settings: StudioVideoSettingsUi,
    durationOptions: List<String>,
    onUpdateSettings: (StudioVideoSettingsUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (durationOptions.size > MAX_DURATION_PILL_OPTIONS) {
        VideoDurationSlider(
            settings = settings,
            durationOptions = durationOptions,
            onUpdateSettings = onUpdateSettings,
            modifier = modifier,
        )
    } else {
        VideoDurationPills(
            settings = settings,
            durationOptions = durationOptions,
            onUpdateSettings = onUpdateSettings,
            modifier = modifier,
        )
    }
}

/** Selected duration label shared by the slider and pills controls. */
private fun selectedDurationLabel(settings: StudioVideoSettingsUi, durationOptions: List<String>): String =
    settings.apiDuration
        ?: durationOptions.firstOrNull { token ->
            token.removeSuffix("s").toIntOrNull() == settings.videoDuration
        }
        ?: "${settings.videoDuration}s"

@Composable
private fun VideoDurationSlider(
    settings: StudioVideoSettingsUi,
    durationOptions: List<String>,
    onUpdateSettings: (StudioVideoSettingsUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedLabel = selectedDurationLabel(settings, durationOptions)
    val selectedIndex = segmentedSelectedIndex(durationOptions, selectedLabel)
    val sliderSteps = (durationOptions.size - 2).coerceAtLeast(0)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = selectedLabel,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "${selectedIndex + 1} / ${durationOptions.size}",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Slider(
            value = selectedIndex.toFloat(),
            onValueChange = { raw ->
                val index = raw.roundToInt().coerceIn(0, durationOptions.lastIndex)
                val durationStr = durationOptions[index]
                val seconds = durationStr.removeSuffix("s").toIntOrNull() ?: settings.videoDuration
                onUpdateSettings(
                    settings.copy(
                        videoDuration = seconds,
                        apiDuration = durationStr,
                    ),
                )
            },
            valueRange = 0f..durationOptions.lastIndex.toFloat(),
            steps = sliderSteps,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun VideoDurationPills(
    settings: StudioVideoSettingsUi,
    durationOptions: List<String>,
    onUpdateSettings: (StudioVideoSettingsUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedLabel = selectedDurationLabel(settings, durationOptions)
    EnclaveSegmentedControl(
        options = durationOptions,
        selectedIndex = segmentedSelectedIndex(durationOptions, selectedLabel),
        onOptionSelected = { index ->
            val durationStr = durationOptions[index]
            val seconds = durationStr.removeSuffix("s").toIntOrNull() ?: settings.videoDuration
            onUpdateSettings(
                settings.copy(
                    videoDuration = seconds,
                    apiDuration = durationStr,
                ),
            )
        },
        modifier = modifier,
    )
}
