package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.EnabledModelsState

/**
 * ENC-437 goldens for the model-configure (per type) detail screen and
 * its role-assignment sheet:
 *
 * - [ModelConfigurationSample] hosted (the SettingsNavigationRoutes
 *   wiring): production [ModelConfigurationScreen] under
 *   `EnclaveGlassHost`, both families x Light/Dark. Tonal exercises the
 *   overlay glass seam (content list as haze source, glazed back
 *   header over the assignment rows); Neo renders the solid in-flow
 *   header. The same sample UNHOSTED under Tonal is the glass pair
 *   (solid header).
 * - [AssignmentSheetSample] staged via `EnclaveStagedSheet` around the
 *   production [AssignmentSelectionContent] body (a live modal sheet
 *   records blank in the harness), both families x Light/Dark. The
 *   sheet already rides `EnclaveModalBottomSheet` chrome; the sample
 *   carries local + API assets so the tab row and asset cards render.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of
 * detailed content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "ModelConfiguration Tonal Light", showBackground = true)
@Composable
fun ModelConfigurationTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ModelConfigurationSample() }
    }
}

@PreviewTest
@Preview(name = "ModelConfiguration Tonal Dark", showBackground = true)
@Composable
fun ModelConfigurationTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ModelConfigurationSample() }
    }
}

@PreviewTest
@Preview(name = "ModelConfiguration Tonal Solid Light", showBackground = true)
@Composable
fun ModelConfigurationTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ModelConfigurationSample()
    }
}

@PreviewTest
@Preview(name = "ModelConfiguration Tonal Solid Dark", showBackground = true)
@Composable
fun ModelConfigurationTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ModelConfigurationSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentSheet Tonal Light", showBackground = true)
@Composable
fun AssignmentSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        AssignmentSheetSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentSheet Tonal Dark", showBackground = true)
@Composable
fun AssignmentSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        AssignmentSheetSample()
    }
}

@PreviewTest
@Preview(name = "EnabledModels Tonal Light", showBackground = true)
@Composable
fun EnabledModelsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsSample() }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsSample() }
    }
}

@PreviewTest
@Preview(name = "EnabledModels ByokTab Tonal Light", showBackground = true)
@Composable
fun EnabledModelsByokTabTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsSample(sourceTab = EnabledModelsSourceTabUi.BYOK) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels ByokTab Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsByokTabTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsSample(sourceTab = EnabledModelsSourceTabUi.BYOK) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels LocalTab Tonal Light", showBackground = true)
@Composable
fun EnabledModelsLocalTabTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsSample(sourceTab = EnabledModelsSourceTabUi.LOCAL) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels LocalTab Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsLocalTabTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsSample(sourceTab = EnabledModelsSourceTabUi.LOCAL) }
    }
}


@PreviewTest
@Preview(name = "EnabledModels MediaTab Tonal Light", showBackground = true)
@Composable
fun EnabledModelsMediaTabTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsSample(sourceTab = EnabledModelsSourceTabUi.MEDIA) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels MediaTab Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsMediaTabTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsSample(sourceTab = EnabledModelsSourceTabUi.MEDIA) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels MediaTabFailed Tonal Light", showBackground = true)
@Composable
fun EnabledModelsMediaTabFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost {
            EnabledModelsSample(
                sourceTab = EnabledModelsSourceTabUi.MEDIA,
                mediaCatalogState =
                    com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState.Failed,
            )
        }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Picker Tonal Light", showBackground = true)
@Composable
fun EnabledModelsPickerTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsPickerSample() }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Sort Tonal Light", showBackground = true)
@Composable
fun EnabledModelsSortTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsSortSample() }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Sort Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsSortTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsSortSample() }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Picker Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsPickerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsPickerSample() }
    }
}

@PreviewTest
@Preview(name = "EnabledModels AvailableOnly Tonal Light", showBackground = true)
@Composable
fun EnabledModelsAvailableOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewAvailableOnlyModelsState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels AvailableOnly Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsAvailableOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewAvailableOnlyModelsState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels EnabledOnly Tonal Light", showBackground = true)
@Composable
fun EnabledModelsEnabledOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewEnabledOnlyModelsState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels EnabledOnly Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsEnabledOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewEnabledOnlyModelsState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortNameAscending Tonal Light", showBackground = true)
@Composable
fun EnabledModelsSortNameAscendingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortNameAscendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortNameAscending Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsSortNameAscendingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortNameAscendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortNameDescending Tonal Light", showBackground = true)
@Composable
fun EnabledModelsSortNameDescendingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortNameDescendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortNameDescending Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsSortNameDescendingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortNameDescendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortPriceDescending Tonal Light", showBackground = true)
@Composable
fun EnabledModelsSortPriceDescendingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortPriceDescendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortPriceDescending Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsSortPriceDescendingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortPriceDescendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortContextAscending Tonal Light", showBackground = true)
@Composable
fun EnabledModelsSortContextAscendingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortContextAscendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortContextAscending Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsSortContextAscendingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortContextAscendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortPriceAscending Tonal Light", showBackground = true)
@Composable
fun EnabledModelsSortPriceAscendingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortPriceAscendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortPriceAscending Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsSortPriceAscendingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortPriceAscendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortContextDescending Tonal Light", showBackground = true)
@Composable
fun EnabledModelsSortContextDescendingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortContextDescendingState) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortContextDescending Tonal Dark", showBackground = true)
@Composable
fun EnabledModelsSortContextDescendingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { EnabledModelsVariantSample(previewSortContextDescendingState) }
    }
}

@Composable
private fun EnabledModelsVariantSample(state: EnabledModelsUiState) {
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        ModelConfigurationScreen(
            uiState = MockSettingsData.baseUiState.copy(enabledModels = state),
            onNavigateBack = {},
            onSetDefaultModel = { _, _ -> },
            onShowAssignmentDialog = { _, _ -> },
        )
    }
}

@Composable
private fun EnabledModelsSortSample() {
    EnclaveStagedSheet {
        EnabledModelsSortContent(
            sortOption = previewSortNameDescendingState.sortOption,
            onSelect = {},
            onDismiss = {},
        )
    }
}

@Composable
private fun EnabledModelsPickerSample() {
    // Picker body staged via the shared harness: a live modal sheet
    // records blank in the harness (see EnclaveStagedSheet).
    EnclaveStagedSheet {
        EnabledProviderPickerContent(
            labs = previewPickerModelsState.labs,
            selectedLabs = previewPickerModelsState.selectedLabs,
            onToggleLab = {},
            onSelectAllLabs = {},
            onDismiss = {},
        )
    }
}

@Composable
private fun ModelConfigurationSample() {
    // LocalContentColor mirrors the app root; previews have no enclosing
    // content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        ModelConfigurationScreen(
            uiState = MockSettingsData.baseUiState,
            onNavigateBack = {},
            onSetDefaultModel = { _, _ -> },
            onShowAssignmentDialog = { _, _ -> },
        )
    }
}

@Composable
private fun EnabledModelsSample(
    sourceTab: EnabledModelsSourceTabUi = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
    mediaCatalogState: com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState =
        com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState.Loaded(
            listOf(
                com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                    id = "fal-ai/flux/schnell",
                    name = "Flux Schnell",
                    tasks = setOf(com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE),
                ),
                com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                    id = "fal-ai/flux/dev",
                    name = "Flux Dev",
                    tasks =
                        setOf(
                            com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE,
                            com.browntowndev.enclave.domain.model.config.MediaTask.EDIT_IMAGE,
                        ),
                ),
            ),
        ),
) {
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        val enabled =
            buildEnabledModelsUiState(
                accountPresence = AccountPresenceUi.SIGNED_IN,
                enabledState =
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5", "google/gemini-3-flash-preview"),
                        isSeeded = true,
                    ),
                transient =
                    EnabledModelsTransientState(
                        tab = ModelConfigurationTabUi.ENABLED_MODELS,
                        sourceTab = sourceTab,
                    ),
                defaultModels = emptyList(),
                catalog =
                    listOf(
                        com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                            modelId = "openai/gpt-5",
                            displayName = "OpenAI: GPT-5",
                            isMultimodal = true,
                            contextLength = 0,
                            promptUsdPerMillion = 0.0,
                            completionUsdPerMillion = 0.0,
                            supportsReasoning = false,
                        ),
                        com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                            modelId = "anthropic/claude-sonnet-4.5",
                            displayName = "Anthropic: Claude Sonnet 4.5",
                            isMultimodal = true,
                            contextLength = 0,
                            promptUsdPerMillion = 0.0,
                            completionUsdPerMillion = 0.0,
                            supportsReasoning = false,
                        ),
                        com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                            modelId = "google/gemini-3-flash-preview",
                            displayName = "Google: Gemini 3 Flash Preview",
                            isMultimodal = true,
                            contextLength = 0,
                            promptUsdPerMillion = 0.0,
                            completionUsdPerMillion = 0.0,
                            supportsReasoning = false,
                        ),
                        // Disabled row (ENC-1042): in the catalog but in
                        // neither the seeded allowlist nor the defaults.
                        com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                            modelId = "deepseek/deepseek-chat-v3.1",
                            displayName = "DeepSeek: DeepSeek V3.1",
                            isMultimodal = false,
                            contextLength = 163840,
                            promptUsdPerMillion = 0.25,
                            completionUsdPerMillion = 0.95,
                            supportsReasoning = true,
                        ),
                    ),
                defaultEnabledIds =
                    setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5", "google/gemini-3-flash-preview"),
                byokState =
                    com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState(
                        enabledConfigIds = setOf("cfg-or-1"),
                        isSeeded = true,
                    ),
                byokCatalog =
                    listOf(
                        ByokEnabledModelCatalogEntry(
                            configId = "cfg-or-1",
                            displayName = "GPT-5.2 Reliability",
                            modelId = "openai/gpt-5.2",
                            isMultimodal = true,
                        ),
                        ByokEnabledModelCatalogEntry(
                            configId = "cfg-or-2",
                            displayName = "Claude Sonnet via OpenRouter",
                            modelId = "anthropic/claude-sonnet-4.5",
                            isMultimodal = false,
                        ),
                    ),
                localState =
                    com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState(
                        enabledConfigIds = setOf("cfg-loc-1"),
                        isSeeded = true,
                    ),
                mediaState =
                    com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState(
                        enabledModelIds = setOf("fal-ai/flux/dev"),
                        isSeeded = true,
                    ),
                mediaCatalogState = mediaCatalogState,
                localCatalog =
                    listOf(
                        LocalEnabledModelCatalogEntry(
                            configId = "cfg-loc-1",
                            displayName = "Default",
                            assetDisplayName = "Meta Llama 3 8B Instruct",
                        ),
                        LocalEnabledModelCatalogEntry(
                            configId = "cfg-loc-2",
                            displayName = "Creative",
                            assetDisplayName = "Meta Llama 3 8B Instruct",
                        ),
                    ),
            )
        ModelConfigurationScreen(
            uiState = MockSettingsData.baseUiState.copy(enabledModels = enabled),
            onNavigateBack = {},
            onSetDefaultModel = { _, _ -> },
            onShowAssignmentDialog = { _, _ -> },
        )
    }
}

@Composable
private fun AssignmentSheetSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Main",
            localAssets = MockSettingsData.localModels,
            apiAssets = MockSettingsData.apiModels,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = {},
            onSelect = {},
        )
    }
}
