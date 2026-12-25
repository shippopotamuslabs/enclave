package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSelectionContent
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * Both-family goldens for the ENC-445 settings sheet spec pass.
 *
 * Sheet samples are staged via the shared `EnclaveStagedSheet` harness
 * (:core:presentation:ui testFixtures, ENC-444), not live `EnclaveModalBottomSheet`s:
 * the preview harness captures a live sheet before its enter animation
 * settles (ENC-443 verified: live-sheet goldens recorded blank in all
 * four combos). Staging reproduces the exact spec chrome (sheet shape,
 * surface, drag handle, scrim) around the production content
 * composables.
 */
@Composable
private fun DataControlsSheetSample() {
    EnclaveStagedSheet {
        DataControlsContent(
            uiState =
                MockSettingsData.baseUiState.copy(
                    home = MockSettingsData.baseUiState.home.copy(isDataControlsSheetOpen = true),
                    dataControls = DataControlsUiState(isSheetOpen = true, canDeleteAccount = true),
                ),
            actions =
                DataControlsActions(
                    onDismiss = {},
                    onAutomaticErrorTrackingChange = {},
                    onRequestDeleteAllChats = {},
                    onConfirmDeleteAllChats = {},
                    onRequestDeleteAllMedia = {},
                    onConfirmDeleteAllMedia = {},
                    onRequestDeleteAllMemories = {},
                    onConfirmDeleteAllMemories = {},
                    onRequestDeleteAllArtifacts = {},
                    onConfirmDeleteAllArtifacts = {},
                    onRequestDeleteAccount = {},
                    onConfirmDeleteAccount = {},
                    onDismissConfirmation = {},
                ),
        )
    }
}

private val ModelSelectionSampleModels =
    listOf(
        DiscoveredApiModelUi(
            modelId = "openai/gpt-4o",
            name = "GPT-4o",
            contextWindowTokens = 128000,
            promptPrice = 5.0,
            completionPrice = 15.0,
            providerName = "OpenAI",
            created = 1715558400L,
        ),
        DiscoveredApiModelUi(
            modelId = "anthropic/claude-3-5-sonnet",
            name = "Claude 3.5 Sonnet",
            contextWindowTokens = 200000,
            promptPrice = 3.0,
            completionPrice = 15.0,
            providerName = "Anthropic",
            created = 1718841600L,
        ),
        DiscoveredApiModelUi(
            modelId = "x-ai/grok",
            name = "Grok",
            contextWindowTokens = 131000,
            promptPrice = 2.0,
            completionPrice = 10.0,
            providerName = "xAI",
            created = 1717545600L,
        ),
    )

@Composable
private fun ModelSelectionSheetSample() {
    EnclaveStagedSheet {
        ModelSelectionContent(
            availableModels = ModelSelectionSampleModels,
            filteredModels = ModelSelectionSampleModels,
            searchQuery = "",
            providerFilters = setOf("OpenAI"),
            sortOption = ModelSortOption.A_TO_Z,
            onUpdateSearchQuery = {},
            onToggleProviderFilter = {},
            onClearProviderFilters = {},
            onUpdateSortOption = {},
            onModelSelected = {},
            onDismissRequest = {},
        )
    }
}

@Composable
private fun OssLicensesSheetSample() {
    EnclaveStagedSheet {
        OssLicensesContent(onDismiss = {}, modifier = Modifier.weight(1f, fill = false))
    }
}

@PreviewTest
@Preview(name = "DataControlsSheet Tonal Light", showBackground = true)
@Composable
fun DataControlsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { DataControlsSheetSample() }
}

@PreviewTest
@Preview(name = "DataControlsSheet Tonal Dark", showBackground = true)
@Composable
fun DataControlsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { DataControlsSheetSample() }
}

@PreviewTest
@Preview(name = "ModelSelectionSheet Tonal Light", showBackground = true)
@Composable
fun ModelSelectionSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ModelSelectionSheetSample() }
}

@PreviewTest
@Preview(name = "ModelSelectionSheet Tonal Dark", showBackground = true)
@Composable
fun ModelSelectionSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ModelSelectionSheetSample() }
}

@PreviewTest
@Preview(name = "OssLicensesSheet Tonal Light", showBackground = true)
@Composable
fun OssLicensesSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { OssLicensesSheetSample() }
}

@PreviewTest
@Preview(name = "OssLicensesSheet Tonal Dark", showBackground = true)
@Composable
fun OssLicensesSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { OssLicensesSheetSample() }
}

