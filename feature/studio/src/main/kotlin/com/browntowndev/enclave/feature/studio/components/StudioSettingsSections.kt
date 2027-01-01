package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.studio.StudioAspectRatioUi
import com.browntowndev.enclave.feature.studio.StudioCapabilitiesUi
import com.browntowndev.enclave.feature.studio.StudioGenerationSettingsUi
import com.browntowndev.enclave.feature.studio.StudioImageSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMediaTypeUi
import com.browntowndev.enclave.feature.studio.StudioMusicSettingsUi
import com.browntowndev.enclave.feature.studio.StudioTemplateUi
import com.browntowndev.enclave.feature.studio.StudioUiState
import com.browntowndev.enclave.feature.studio.StudioVideoSettingsUi

@Composable
internal fun SettingsPane(
    state: StudioUiState,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    onContinualModeChange: (Boolean) -> Unit,
    onMediaTypeChange: (StudioMediaTypeUi) -> Unit,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
) {
    val scrollState = rememberScrollState()
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState),
        horizontalAlignment = Alignment.Start,
    ) {
        EnclaveSegmentedControl(
            options =
                listOf(
                    StudioMediaTypeUi.IMAGE.displayName,
                    StudioMediaTypeUi.VIDEO.displayName,
                    StudioMediaTypeUi.MUSIC.displayName,
                ),
            selectedIndex =
                when (state.mediaType) {
                    StudioMediaTypeUi.IMAGE -> 0
                    StudioMediaTypeUi.VIDEO -> 1
                    StudioMediaTypeUi.MUSIC -> 2
                },
            onOptionSelected = { index ->
                val type =
                    when (index) {
                        0 -> StudioMediaTypeUi.IMAGE
                        1 -> StudioMediaTypeUi.VIDEO
                        else -> StudioMediaTypeUi.MUSIC
                    }
                onMediaTypeChange(type)
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = ShippopotamusSpacing.s16),
        )

        when (state.mediaType) {
            StudioMediaTypeUi.IMAGE,
            StudioMediaTypeUi.VIDEO,
            -> {
                VisualSettingsSection(
                    state = state,
                    onUpdateSettings = onUpdateSettings,
                    onContinualModeChange = onContinualModeChange,
                    onTemplateSelected = onTemplateSelected,
                )
            }
            StudioMediaTypeUi.MUSIC -> {
                MusicSettingsSection(
                    settings = state.settings as? StudioMusicSettingsUi ?: StudioMusicSettingsUi(),
                    capabilities = state.capabilities,
                    isCapabilitiesLoading = state.isCapabilitiesLoading,
                    onUpdateSettings = onUpdateSettings,
                )
            }
        }
    }
}

@Composable
private fun VisualSettingsSection(
    state: StudioUiState,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    onContinualModeChange: (Boolean) -> Unit,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
) {
    VisualStylePresetsSection(
        templates = state.templates,
        selectedTemplateId = state.selectedTemplateId,
        onTemplateSelected = onTemplateSelected,
    )

    EnclaveSectionHeader(text = "General")
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))

    AspectRatioSettingsCard(
        settings = state.settings,
        capabilities = state.capabilities,
        isCapabilitiesLoading = state.isCapabilitiesLoading,
        onUpdateSettings = onUpdateSettings,
    )

    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))

    when (state.mediaType) {
        StudioMediaTypeUi.VIDEO -> {
            VideoSettingsSection(
                settings = state.settings as? StudioVideoSettingsUi ?: StudioVideoSettingsUi(),
                capabilities = state.capabilities,
                isCapabilitiesLoading = state.isCapabilitiesLoading,
                onUpdateSettings = onUpdateSettings,
            )
        }
        StudioMediaTypeUi.IMAGE -> {
            ImageSettingsSection(
                imageSettingsSectionArgs = ImageSettingsSectionArgs(
                    settings = state.settings as? StudioImageSettingsUi ?: StudioImageSettingsUi(),
                    capabilities = state.capabilities,
                    isCapabilitiesLoading = state.isCapabilitiesLoading,
                    continualMode = state.continualMode,
                    onUpdateSettings = onUpdateSettings,
                    onContinualModeChange = onContinualModeChange,
                ),
            )
        }
        StudioMediaTypeUi.MUSIC -> Unit
    }
}

@Composable
private fun VisualStylePresetsSection(
    templates: List<StudioTemplateUi>,
    selectedTemplateId: String?,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
) {
    EnclaveSectionHeader(text = "Visual Style Presets")
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    StudioTemplateRow(
        templates = templates,
        selectedTemplateId = selectedTemplateId,
        onTemplateSelected = onTemplateSelected,
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
}

@Composable
private fun AspectRatioSettingsCard(
    settings: StudioGenerationSettingsUi,
    capabilities: StudioCapabilitiesUi?,
    isCapabilitiesLoading: Boolean,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
) {
    SettingsCard {
        Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
            Text(
                text = "Aspect Ratio",
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "For text-to-video and text-to-image generations",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )

            Spacer(modifier = Modifier.height(20.dp))

            AspectRatioSettingsContent(
                settings = settings,
                capabilities = capabilities,
                isCapabilitiesLoading = isCapabilitiesLoading,
                onUpdateSettings = onUpdateSettings,
            )
        }
    }
}

@Composable
private fun AspectRatioSettingsContent(
    settings: StudioGenerationSettingsUi,
    capabilities: StudioCapabilitiesUi?,
    isCapabilitiesLoading: Boolean,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
) {
    if (isCapabilitiesLoading) {
        StudioAspectRatioShimmer()
        return
    }

    if (capabilities == null) {
        return
    }

    if (capabilities.supportedAspectRatios.isEmpty()) {
        Text(
            text = "No aspect ratios supported",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        return
    }

    val currentRatio =
        when (settings) {
            is StudioImageSettingsUi -> settings.aspectRatio
            is StudioVideoSettingsUi -> settings.aspectRatio
            is StudioMusicSettingsUi -> StudioAspectRatioUi.ONE_ONE
        }

    AspectRatioSelector(
        selected = currentRatio,
        options = capabilities.supportedAspectRatios,
        onSelected = { ratio ->
            val updated =
                when (settings) {
                    is StudioImageSettingsUi -> settings.copy(aspectRatio = ratio)
                    is StudioVideoSettingsUi -> settings.copy(aspectRatio = ratio)
                    is StudioMusicSettingsUi -> settings
                }
            onUpdateSettings(updated)
        },
    )
}

@Composable
private fun VideoSettingsSection(
    settings: StudioVideoSettingsUi,
    capabilities: StudioCapabilitiesUi?,
    isCapabilitiesLoading: Boolean,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
) {
    EnclaveSectionHeader(text = "Video")
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))

    if (isCapabilitiesLoading) {
        CapabilitiesLoadingShimmer(rowCount = 2)
        return
    }

    capabilities?.let { caps ->
        GroupedSettingsCard {
            val durationOptions =
                caps.supportedVideoDurationTokens.ifEmpty {
                    caps.supportedVideoDurations.map { "${it}s" }
                }
            if (durationOptions.isNotEmpty()) {
                SettingRow(
                    config =
                        SettingRowConfig(
                            label = "Duration",
                            controlFullWidth = true,
                        ),
                ) {
                    VideoDurationControl(
                        settings = settings,
                        durationOptions = durationOptions,
                        onUpdateSettings = { updated -> onUpdateSettings(updated) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (durationOptions.isNotEmpty() && caps.supportedVideoResolutions.isNotEmpty()) {
                SettingsGroupDivider()
            }
            if (caps.supportedVideoResolutions.isNotEmpty()) {
                SettingRow(
                    config =
                        SettingRowConfig(
                            label = "Resolution",
                            controlFullWidth = true,
                        ),
                ) {
                    EnclaveSegmentedControl(
                        options = caps.supportedVideoResolutions,
                        selectedIndex =
                            segmentedSelectedIndex(caps.supportedVideoResolutions, settings.videoResolution),
                        onOptionSelected = { index ->
                            onUpdateSettings(
                                settings.copy(videoResolution = caps.supportedVideoResolutions[index]),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

internal data class ImageSettingsSectionArgs(
    val settings: StudioImageSettingsUi,
    val capabilities: StudioCapabilitiesUi?,
    val isCapabilitiesLoading: Boolean,
    val continualMode: Boolean,
    val onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    val onContinualModeChange: (Boolean) -> Unit,
)

@Composable
private fun ImageSettingsSection(
    imageSettingsSectionArgs: ImageSettingsSectionArgs,
) {
    EnclaveSectionHeader(text = "Image")
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))

    if (imageSettingsSectionArgs.isCapabilitiesLoading) {
        CapabilitiesLoadingShimmer(rowCount = 1)
        return
    }

    imageSettingsSectionArgs.capabilities?.let { caps ->
        GroupedSettingsCard {
            ImageQualitySetting(caps =
                caps, settings = imageSettingsSectionArgs.settings, onUpdateSettings = imageSettingsSectionArgs.onUpdateSettings)
            ImageResolutionSetting(caps =
                caps, settings = imageSettingsSectionArgs.settings, onUpdateSettings = imageSettingsSectionArgs.onUpdateSettings)
            ImageStepsSetting(caps =
                caps, settings = imageSettingsSectionArgs.settings, onUpdateSettings = imageSettingsSectionArgs.onUpdateSettings)
            if (imageSettingsSectionArgs.settings.referenceImageUri != null) {
                Img2ImgDenoiseSetting(
                    settings = imageSettingsSectionArgs.settings,
                    onUpdateSettings = imageSettingsSectionArgs.onUpdateSettings,
                )
                SettingsGroupDivider()
            }
            ImageGenerationFooter(
                settings = imageSettingsSectionArgs.settings,
                continualMode = imageSettingsSectionArgs.continualMode,
                onUpdateSettings = imageSettingsSectionArgs.onUpdateSettings,
                onContinualModeChange = imageSettingsSectionArgs.onContinualModeChange,
            )
        }
    }
}

@Composable
private fun ImageQualitySetting(
    caps: StudioCapabilitiesUi,
    settings: StudioImageSettingsUi,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
) {
    val qualityOptions = caps.supportedImageQualities.map { it.displayName }
    if (qualityOptions.isNotEmpty()) {
        SettingRow(
            config =
                SettingRowConfig(
                    label = "Quality",
                    subLabel = "Speed for faster generations; Quality for higher fidelity.",
                    controlFullWidth = true,
                ),
        ) {
            EnclaveSegmentedControl(
                options = qualityOptions,
                selectedIndex = segmentedSelectedIndex(qualityOptions, settings.quality.displayName),
                onOptionSelected = { index ->
                    val qualityDisplayName = qualityOptions[index]
                    val quality =
                        caps.supportedImageQualities.first {
                            it.displayName == qualityDisplayName
                        }
                    onUpdateSettings(settings.copy(quality = quality))
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SettingsGroupDivider()
    }
}

@Composable
private fun ImageResolutionSetting(
    caps: StudioCapabilitiesUi,
    settings: StudioImageSettingsUi,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
) {
    val resolutionOptions = caps.supportedImageResolutions
    if (resolutionOptions.isNotEmpty()) {
        SettingRow(
            config =
                SettingRowConfig(
                    label = "Resolution",
                    controlFullWidth = true,
                ),
        ) {
            val selectedResolution =
                settings.imageResolution?.takeIf { it in resolutionOptions }
                    ?: resolutionOptions.first()
            EnclaveSegmentedControl(
                options = resolutionOptions,
                selectedIndex = segmentedSelectedIndex(resolutionOptions, selectedResolution),
                onOptionSelected = { index ->
                    onUpdateSettings(settings.copy(imageResolution = resolutionOptions[index]))
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SettingsGroupDivider()
    }
}

@Composable
private fun ImageStepsSetting(
    caps: StudioCapabilitiesUi,
    settings: StudioImageSettingsUi,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
) {
    if (caps.supportedImageSteps.isNotEmpty()) {
        val stepOptions = caps.supportedImageSteps.map(Int::toString)
        val selectedStep =
            (settings.diffusionSteps ?: caps.defaultImageStep ?: caps.supportedImageSteps.first())
                .toString()
        SettingRow(
            config =
                SettingRowConfig(
                    label = "Diffusion Steps",
                    controlFullWidth = true,
                ),
        ) {
            EnclaveSegmentedControl(
                options = stepOptions,
                selectedIndex = segmentedSelectedIndex(stepOptions, selectedStep),
                onOptionSelected = { index ->
                    onUpdateSettings(settings.copy(diffusionSteps = stepOptions[index].toInt()))
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SettingsGroupDivider()
    }
}
