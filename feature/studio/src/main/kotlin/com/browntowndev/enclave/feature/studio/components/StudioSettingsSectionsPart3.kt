package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.StudioImageSettingsUi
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

@Composable
internal fun GenerationCountPicker(
    count: Int,
    onCountChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveStepper(
        value = count,
        onValueChange = onCountChange,
        modifier = modifier,
        min = StudioImageSettingsUi.MIN_GENERATION_COUNT,
        max = StudioImageSettingsUi.MAX_GENERATION_COUNT,
    )
}

private const val IMG2IMG_DENOISE_TOOLTIP =
    "Controls how much the model changes your reference photo. " +
        "Lower values preserve more of the original image; higher values follow the prompt more freely."

@Composable
internal fun Img2ImgDenoiseSetting(
    settings: StudioImageSettingsUi,
    onUpdateSettings: (StudioImageSettingsUi) -> Unit,
) {
    val denoiseRange =
        StudioImageSettingsUi.MIN_IMG2IMG_DENOISE_STRENGTH..StudioImageSettingsUi.MAX_IMG2IMG_DENOISE_STRENGTH
    val value = settings.img2ImgDenoiseStrength.coerceIn(denoiseRange)
    val valueLabel = "${(value * 100).roundToInt()}%"

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Edit Strength",
                    style = EnclaveThemeAccessor.spec.typography.titleMedium,
                )
                PersistentTooltip(description = IMG2IMG_DENOISE_TOOLTIP)
            }
            Text(
                text = valueLabel,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            )
        }
        Slider(
            value = value,
            onValueChange = { newValue ->
                onUpdateSettings(settings.copy(img2ImgDenoiseStrength = newValue.coerceIn(denoiseRange)))
            },
            valueRange = denoiseRange,
        )
    }
}

@Composable
internal fun MusicSliderSetting(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = EnclaveThemeAccessor.spec.typography.titleMedium)
        Text(valueText, style = EnclaveThemeAccessor.spec.typography.bodyMedium)
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
    )
}

@Composable
internal fun GroupedSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
internal fun SettingsGroupDivider() {
    EnclaveDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = EnclaveThemeAccessor.spec.surfacePolicy.outlinedBorderWidth,
        color = enclaveBorderColor(),
    )
}

@Composable
internal fun SettingsCard(
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    EnclaveSurface(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape),
        color = EnclaveThemeAccessor.colors.surfaceRaised,
        shape = shape,
    ) {
        content()
    }
}
