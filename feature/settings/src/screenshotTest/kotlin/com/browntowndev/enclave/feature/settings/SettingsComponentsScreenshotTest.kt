package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Both-family screenshot goldens for migrated settings surfaces (ENC-418):
 * provider card row, model selection card, and the OSS licenses sheet,
 * rendered with fake state in both families x Light + Dark.
 */
@PreviewTest
@Preview(name = "SettingsProviderCard Tonal Light", showBackground = true)
@Composable
fun SettingsProviderCardTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SettingsProviderCardSample()
    }
}

@PreviewTest
@Preview(name = "SettingsProviderCard Tonal Dark", showBackground = true)
@Composable
fun SettingsProviderCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SettingsProviderCardSample()
    }
}

@PreviewTest
@Preview(name = "SettingsProviderCard Neo Light", showBackground = true)
@Composable
fun SettingsProviderCardNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsProviderCardSample()
    }
}

@PreviewTest
@Preview(name = "SettingsProviderCard Neo Dark", showBackground = true)
@Composable
fun SettingsProviderCardNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsProviderCardSample()
    }
}

@Composable
private fun SettingsProviderCardSample() {
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsProviderCard(
                title = "OpenAI",
                subtitle = "Cloud API provider",
                onClick = {},
            )
            SettingsProviderCard(
                title = "Local Models",
                subtitle = "On-device GGUF models",
                onClick = {},
            )
        }
    }
}

@PreviewTest
@Preview(name = "SettingsAssignmentRow Tonal Light", showBackground = true)
@Composable
fun SettingsAssignmentRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SettingsAssignmentRowSample()
    }
}

@PreviewTest
@Preview(name = "SettingsAssignmentRow Tonal Dark", showBackground = true)
@Composable
fun SettingsAssignmentRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SettingsAssignmentRowSample()
    }
}

@PreviewTest
@Preview(name = "SettingsAssignmentRow Neo Light", showBackground = true)
@Composable
fun SettingsAssignmentRowNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsAssignmentRowSample()
    }
}

@PreviewTest
@Preview(name = "SettingsAssignmentRow Neo Dark", showBackground = true)
@Composable
fun SettingsAssignmentRowNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsAssignmentRowSample()
    }
}

@Composable
private fun SettingsAssignmentRowSample() {
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsAssignmentRow(
                displayLabel = "General Chat",
                presetName = "Gemma 3n",
                providerName = "Local",
                modelName = "gemma-3n-it.gguf",
                isMultimodal = true,
                modelTypeDescription = "Multimodal model",
                onEditClick = {},
            )
            SettingsAssignmentRowSkeleton(
                shimmer =
                    EnclaveShimmer(
                        progressState = remember { mutableStateOf(0.5f) },
                        baseColor = Color.LightGray,
                        highlightColor = Color.Gray,
                    ),
            )
        }
    }
}

@PreviewTest
@Preview(name = "SettingsModelCard Tonal Light", showBackground = true)
@Composable
fun SettingsModelCardTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SettingsModelCardSample()
    }
}

@PreviewTest
@Preview(name = "SettingsModelCard Tonal Dark", showBackground = true)
@Composable
fun SettingsModelCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SettingsModelCardSample()
    }
}

@PreviewTest
@Preview(name = "SettingsModelCard Neo Light", showBackground = true)
@Composable
fun SettingsModelCardNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsModelCardSample()
    }
}

@PreviewTest
@Preview(name = "SettingsModelCard Neo Dark", showBackground = true)
@Composable
fun SettingsModelCardNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsModelCardSample()
    }
}

@Composable
private fun SettingsModelCardSample() {
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            DefaultAssignmentsCard(
                title = "General Chat",
                assignments =
                    MockSettingsData.baseUiState.assignments.assignments
                        .take(3),
                onEditAssignment = {},
                isLoading = false,
                shimmer =
                    EnclaveShimmer(
                        progressState = remember { mutableStateOf(0f) },
                        baseColor = Color.LightGray,
                        highlightColor = Color.Gray,
                    ),
                skeletonCount = 2,
            )
        }
    }
}

@PreviewTest
@Preview(name = "SettingsByokFields Tonal Light", showBackground = true)
@Composable
fun SettingsByokFieldsTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SettingsByokFieldsSample()
    }
}

@PreviewTest
@Preview(name = "SettingsByokFields Tonal Dark", showBackground = true)
@Composable
fun SettingsByokFieldsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SettingsByokFieldsSample()
    }
}

@PreviewTest
@Preview(name = "SettingsByokFields Neo Light", showBackground = true)
@Composable
fun SettingsByokFieldsNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsByokFieldsSample()
    }
}

@PreviewTest
@Preview(name = "SettingsByokFields Neo Dark", showBackground = true)
@Composable
fun SettingsByokFieldsNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsByokFieldsSample()
    }
}

@Composable
private fun SettingsByokFieldsSample() {
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        ByokConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = MockSettingsData.apiModels[0],
                            presetDraft = null,
                        ),
                ),
            onNavigateToCustomHeaders = {},
            apiKey = "sk-....",
            searchApiKey = "",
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
