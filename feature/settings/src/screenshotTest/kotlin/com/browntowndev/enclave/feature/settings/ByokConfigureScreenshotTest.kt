package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * ENC-431 goldens for the BYOK configure detail screen and provider sheets:
 *
 * - [ByokConfigureSample] hosted (the SettingsNavigationRoutes wiring):
 *   production [ByokConfigureScreen] under `EnclaveGlassHost` in its three
 *   modes (credentials, preset, web search), both families x Light/Dark.
 *   Tonal exercises the overlay glass seam (form column as haze source,
 *   glazed back header); Neo renders the solid in-flow header.
 * - The credentials sample UNHOSTED under Tonal (the glass pair): no glass
 *   host, so the header renders solid — hosted vs solid proves the seam.
 * - Staged provider-sheet contents ([ByokAssetListView] /
 *   [ByokConfigListView], the production content of `ByokBottomSheet`) via
 *   the shared `EnclaveStagedSheet` harness, both families x Light/Dark:
 *   a live sheet records blank in the preview harness (ENC-443/445).
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */
private enum class ByokConfigureMode { CREDENTIALS, CREDENTIALS_SAVING, PRESET, PRESET_DISABLED, SEARCH }

@PreviewTest
@Preview(name = "ByokConfigure Credentials Tonal Light", showBackground = true)
@Composable
fun ByokConfigureCredentialsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.CREDENTIALS) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Credentials Tonal Dark", showBackground = true)
@Composable
fun ByokConfigureCredentialsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.CREDENTIALS) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Credentials Tonal Solid Light", showBackground = true)
@Composable
fun ByokConfigureCredentialsTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ByokConfigureSample(ByokConfigureMode.CREDENTIALS)
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Credentials Tonal Solid Dark", showBackground = true)
@Composable
fun ByokConfigureCredentialsTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ByokConfigureSample(ByokConfigureMode.CREDENTIALS)
    }
}

// ENC-1165: credentials save in flight (disabled Save + progress).
@PreviewTest
@Preview(name = "ByokConfigure CredentialsSaving Tonal Light", showBackground = true)
@Composable
fun ByokConfigureCredentialsSavingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.CREDENTIALS_SAVING) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure CredentialsSaving Tonal Dark", showBackground = true)
@Composable
fun ByokConfigureCredentialsSavingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.CREDENTIALS_SAVING) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Preset Tonal Light", showBackground = true)
@Composable
fun ByokConfigurePresetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.PRESET) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Preset Tonal Dark", showBackground = true)
@Composable
fun ByokConfigurePresetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.PRESET) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Preset Disabled Tonal Light", showBackground = true)
@Composable
fun ByokConfigurePresetDisabledTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.PRESET_DISABLED) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Preset Disabled Tonal Dark", showBackground = true)
@Composable
fun ByokConfigurePresetDisabledTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.PRESET_DISABLED) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Search Tonal Light", showBackground = true)
@Composable
fun ByokConfigureSearchTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.SEARCH) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Search Tonal Dark", showBackground = true)
@Composable
fun ByokConfigureSearchTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.SEARCH) }
    }
}

@PreviewTest
@Preview(name = "ByokSheet Assets Tonal Light", showBackground = true)
@Composable
fun ByokSheetAssetsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ByokAssetListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Assets Tonal Dark", showBackground = true)
@Composable
fun ByokSheetAssetsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ByokAssetListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Configs Tonal Light", showBackground = true)
@Composable
fun ByokSheetConfigsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ByokConfigListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Configs Tonal Dark", showBackground = true)
@Composable
fun ByokSheetConfigsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ByokConfigListSample()
    }
}

@Composable
private fun ByokConfigureSample(mode: ByokConfigureMode) {
    val asset = MockSettingsData.apiModels[0]
    val uiState =
        when (mode) {
            ByokConfigureMode.CREDENTIALS ->
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(assetDraft = asset, presetDraft = null),
                )
            ByokConfigureMode.CREDENTIALS_SAVING ->
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = asset,
                            presetDraft = null,
                            isSavingCredentials = true,
                        ),
                )
            ByokConfigureMode.PRESET ->
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = asset,
                            presetDraft = asset.configurations[0],
                        ),
                )
            // No model picked yet: blank modelId disables Save (ENC-1167).
            ByokConfigureMode.PRESET_DISABLED ->
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = asset,
                            presetDraft = asset.configurations[0].copy(modelId = ""),
                        ),
                )
            ByokConfigureMode.SEARCH ->
                MockSettingsData.baseUiState.copy(
                    searchSkillEditor =
                        SearchSkillEditorUiState(
                            isEditing = true,
                            enabled = true,
                            tavilyKeyPresent = true,
                        ),
                )
        }
    // LocalContentColor mirrors the app root the SettingsByokFields seed
    // sample also pins; previews have no enclosing content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        ByokConfigureScreen(
            uiState = uiState,
            onNavigateToCustomHeaders = {},
            apiKey = "sk-....",
            searchApiKey = "tvly-....",
            onNavigateBack = {},
            onApiModelAssetFieldChange = {},
            onApiModelConfigFieldChange = {},
            onApiKeyChange = {},
            onSearchEnabledChange = {},
            onSearchApiKeyChange = {},
            onClearSearchApiKey = {},
            onSelectReusableApiCredential = {},
            onFetchApiModels = {},
            onTestApiProviderConnection = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
            onSaveApiCredentials = {},
            onSaveApiModelConfig = {},
            onSaveSearchSettings = {},
        )
    }
}

@Composable
private fun ByokAssetListSample() {
    EnclaveStagedSheet {
        ByokAssetListView(
            apiModels = MockSettingsData.apiModels,
            callbacks =
                ByokAssetListCallbacks(
                onDismiss = {},
                onSelectAsset = {},
                onEditAsset = {},
                onRequestDeleteAsset = {},
                onAddAsset = {},
                ),
        )
    }
}

@Composable
private fun ByokConfigListSample() {
    EnclaveStagedSheet {
        ByokConfigListView(
            asset = MockSettingsData.apiModels[0],
            callbacks =
                ByokConfigListCallbacks(
                onDismiss = {},
                onBack = {},
                onEditAsset = {},
                onRequestDeleteAsset = {},
                onEditConfig = {},
                onRequestDeleteConfig = {},
                onAddConfig = {},
                ),
        )
    }
}

