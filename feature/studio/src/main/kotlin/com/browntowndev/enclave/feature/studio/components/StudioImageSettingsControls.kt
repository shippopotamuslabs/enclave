package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.StudioGenerationSettingsUi
import com.browntowndev.enclave.feature.studio.StudioImageSettingsUi
import kotlin.math.roundToInt

@Composable
internal fun ImageGenerationFooter(
    settings: StudioImageSettingsUi,
    continualMode: Boolean,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    onContinualModeChange: (Boolean) -> Unit,
) {
    SettingRow(config = SettingRowConfig(label = "Generation Count")) {
        GenerationCountPicker(
            count = settings.generationCount,
            onCountChange = { newValue ->
                onUpdateSettings(settings.copy(generationCount = newValue))
            },
        )
    }
    SettingsGroupDivider()
    SettingRow(
        config =
            SettingRowConfig(
                label = "Generative Scrolling",
                subLabel = "Generate new images as you scroll.",
            ),
    ) {
        EnclaveSwitch(
            checked = continualMode,
            onCheckedChange = onContinualModeChange,
        )
    }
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
