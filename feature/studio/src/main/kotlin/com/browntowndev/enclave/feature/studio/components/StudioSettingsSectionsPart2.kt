package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.EnclaveSkeletonBox
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.component.rememberEnclaveShimmer
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.studio.StudioCapabilitiesUi
import com.browntowndev.enclave.feature.studio.StudioGenerationSettingsUi
import com.browntowndev.enclave.feature.studio.StudioImageSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMusicSettingsUi

@Composable
internal fun ImageGenerationFooter(
    settings: StudioImageSettingsUi,
    continualMode: Boolean,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    onContinualModeChange: (Boolean) -> Unit,
) {
    SettingRow(label = "Generation Count") {
        GenerationCountPicker(
            count = settings.generationCount,
            onCountChange = { newValue ->
                onUpdateSettings(settings.copy(generationCount = newValue))
            },
        )
    }
    SettingsGroupDivider()
    SettingRow(
        label = "Generative Scrolling",
        subLabel = "Generate new images as you scroll.",
    ) {
        EnclaveSwitch(
            checked = continualMode,
            onCheckedChange = onContinualModeChange,
        )
    }
}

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
internal fun CapabilitiesLoadingShimmer(rowCount: Int) {
    SettingsCard {
        StudioSettingsShimmerBlock(
            rowCount = rowCount,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun StudioSettingsShimmerBar(
    shimmer: EnclaveShimmer,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 40.dp,
) {
    EnclaveSkeletonBox(
        shimmer = shimmer,
        modifier =
            modifier
                .fillMaxWidth()
                .height(height),
        shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner),
    )
}

@Composable
private fun StudioSettingsShimmerBlock(
    rowCount: Int,
    modifier: Modifier = Modifier,
) {
    val shimmer = rememberEnclaveShimmer(label = "studioSettingsShimmer")
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        repeat(rowCount) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioSettingsShimmerBar(
                    shimmer = shimmer,
                    height = 16.dp,
                    modifier = Modifier.fillMaxWidth(0.35f),
                )
                StudioSettingsShimmerBar(shimmer = shimmer)
            }
        }
    }
}

@Composable
internal fun StudioAspectRatioShimmer(modifier: Modifier = Modifier) {
    val shimmer = rememberEnclaveShimmer(label = "studioAspectShimmer")
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(5, key = { index -> "template-skeleton-$index" }, contentType = { "aspect_ratio_skeleton" }) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EnclaveSkeletonBox(
                    shimmer = shimmer,
                    modifier =
                        Modifier
                            .size(width = 48.dp, height = 64.dp),
                    shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
                )
                EnclaveSkeletonBox(
                    shimmer = shimmer,
                    modifier =
                        Modifier
                            .width(32.dp)
                            .height(12.dp),
                    shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
                )
            }
        }
    }
}
