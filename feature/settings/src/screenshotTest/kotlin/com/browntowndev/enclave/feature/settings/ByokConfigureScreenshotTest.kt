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
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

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
private enum class ByokConfigureMode { CREDENTIALS, PRESET, SEARCH }

@PreviewTest
@Preview(name = "ByokConfigure Credentials Tonal Light", showBackground = true)
@Composable
fun ByokConfigureCredentialsTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.CREDENTIALS) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Credentials Tonal Dark", showBackground = true)
@Composable
fun ByokConfigureCredentialsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.CREDENTIALS) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Credentials Neo Light", showBackground = true)
@Composable
fun ByokConfigureCredentialsNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.CREDENTIALS) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Credentials Neo Dark", showBackground = true)
@Composable
fun ByokConfigureCredentialsNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.CREDENTIALS) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Credentials Tonal Solid Light", showBackground = true)
@Composable
fun ByokConfigureCredentialsTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ByokConfigureSample(ByokConfigureMode.CREDENTIALS)
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Credentials Tonal Solid Dark", showBackground = true)
@Composable
fun ByokConfigureCredentialsTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ByokConfigureSample(ByokConfigureMode.CREDENTIALS)
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Preset Tonal Light", showBackground = true)
@Composable
fun ByokConfigurePresetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.PRESET) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Preset Tonal Dark", showBackground = true)
@Composable
fun ByokConfigurePresetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.PRESET) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Preset Neo Light", showBackground = true)
@Composable
fun ByokConfigurePresetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.PRESET) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Preset Neo Dark", showBackground = true)
@Composable
fun ByokConfigurePresetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.PRESET) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Search Tonal Light", showBackground = true)
@Composable
fun ByokConfigureSearchTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.SEARCH) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Search Tonal Dark", showBackground = true)
@Composable
fun ByokConfigureSearchTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.SEARCH) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Search Neo Light", showBackground = true)
@Composable
fun ByokConfigureSearchNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.SEARCH) }
    }
}

@PreviewTest
@Preview(name = "ByokConfigure Search Neo Dark", showBackground = true)
@Composable
fun ByokConfigureSearchNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { ByokConfigureSample(ByokConfigureMode.SEARCH) }
    }
}

@PreviewTest
@Preview(name = "ByokSheet Assets Tonal Light", showBackground = true)
@Composable
fun ByokSheetAssetsTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ByokAssetListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Assets Tonal Dark", showBackground = true)
@Composable
fun ByokSheetAssetsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ByokAssetListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Assets Neo Light", showBackground = true)
@Composable
fun ByokSheetAssetsNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ByokAssetListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Assets Neo Dark", showBackground = true)
@Composable
fun ByokSheetAssetsNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ByokAssetListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Configs Tonal Light", showBackground = true)
@Composable
fun ByokSheetConfigsTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ByokConfigListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Configs Tonal Dark", showBackground = true)
@Composable
fun ByokSheetConfigsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ByokConfigListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Configs Neo Light", showBackground = true)
@Composable
fun ByokSheetConfigsNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ByokConfigListSample()
    }
}

@PreviewTest
@Preview(name = "ByokSheet Configs Neo Dark", showBackground = true)
@Composable
fun ByokSheetConfigsNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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
            ByokConfigureMode.PRESET ->
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = asset,
                            presetDraft = asset.configurations[0],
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
            onDismiss = {},
            onSelectAsset = {},
            onRequestDeleteAsset = {},
            onAddAsset = {},
        )
    }
}

@Composable
private fun ByokConfigListSample() {
    EnclaveStagedSheet {
        ByokConfigListView(
            asset = MockSettingsData.apiModels[0],
            onDismiss = {},
            onBack = {},
            onEditAsset = {},
            onRequestDeleteAsset = {},
            onEditConfig = {},
            onRequestDeleteConfig = {},
            onAddConfig = {},
        )
    }
}

