package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.studio.StudioCapabilitiesUi
import com.browntowndev.enclave.feature.studio.StudioGenerationSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMusicSettingsUi

@Composable
internal fun MusicSettingsSection(
    settings: StudioMusicSettingsUi,
    capabilities: StudioCapabilitiesUi?,
    isCapabilitiesLoading: Boolean,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
) {
    val durationRange =
        capabilities?.let { it.musicDurationStart.toFloat()..it.musicDurationEnd.toFloat() }
            ?: 5f..120f
    val tempoRange =
        capabilities?.let { it.musicTempoStart.toFloat()..it.musicTempoEnd.toFloat() }
            ?: 60f..200f
    EnclaveSectionHeader(text = "Music Configuration")
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))

    if (isCapabilitiesLoading) {
        CapabilitiesLoadingShimmer(rowCount = 2)
        return
    }

    SettingsCard {
        Column(modifier = Modifier.padding(16.dp)) {
            MusicSliderSetting(
                label = "Duration",
                valueText = "${settings.duration}s",
                value = settings.duration.toFloat().coerceIn(durationRange),
                valueRange = durationRange,
                onValueChange = { onUpdateSettings(settings.copy(duration = it.toInt())) },
            )

            Spacer(modifier = Modifier.height(16.dp))

            MusicSliderSetting(
                label = "Tempo",
                valueText = "${settings.tempo} BPM",
                value = settings.tempo.toFloat().coerceIn(tempoRange),
                valueRange = tempoRange,
                onValueChange = { onUpdateSettings(settings.copy(tempo = it.toInt())) },
            )
        }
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
