package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.TtsConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.isTtsProviderSaveEnabled
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

// ENC-1438 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsConfigureScreen(
    uiState: SettingsUiState,
    apiKey: String,
    onNavigateBack: () -> Unit,
    onTtsAssetFieldChange: (TtsProviderAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    onSaveTtsProvider: () -> Unit,
    onFetchApiModels: () -> Unit,
    onUpdateModelSearchQuery: (String) -> Unit,
    onToggleModelProviderFilter: (String) -> Unit,
    onClearModelProviderFilters: () -> Unit,
    onUpdateModelSortOption: (ModelSortOption) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val draft = uiState.ttsProviderEditor.assetDraft ?: TtsProviderAssetUi()
    val isKeySaved = uiState.ttsProviderEditor.selectedReusableCredential != null || draft.id.isNotEmpty()

    val isSaveEnabled =
        isTtsProviderSaveEnabled(
            displayName = draft.displayName,
            voiceName = draft.voiceName,
            apiKeyPresent = apiKey.isNotBlank() || isKeySaved,
        )

    EnclaveProviderConfigureScaffold(
        title = "TTS Provider",
        saveText = "Save TTS Provider",
        saveEnabled = isSaveEnabled,
        onNavigateBack = onNavigateBack,
        onSave = onSaveTtsProvider,
        snackbarHostState = snackbarHostState,
    ) {
        TtsConfigurationForm(
            draft = draft,
            discovery = uiState.ttsProviderEditor.discovery,
            reusableCredentials =
                reusableCredentialsForProvider(
                    provider = draft.provider,
                    apiAssets = uiState.apiProvidersSheet.assets,
                    mediaAssets = uiState.mediaProvidersSheet.assets,
                    ttsAssets = uiState.ttsProvidersSheet.assets,
                    excludeTtsProviderId = draft.id.takeIf { it.isNotEmpty() },
                ),
            selectedReusableCredential = uiState.ttsProviderEditor.selectedReusableCredential,
            apiKey = apiKey,
            onAssetChange = onTtsAssetFieldChange,
            onApiKeyChange = onApiKeyChange,
            onSelectReusableApiCredential = onSelectReusableApiCredential,
            discoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = onFetchApiModels,
                    onUpdateSearchQuery = onUpdateModelSearchQuery,
                    onToggleProviderFilter = onToggleModelProviderFilter,
                    onClearProviderFilters = onClearModelProviderFilters,
                    onUpdateSortOption = onUpdateModelSortOption,
                ),
        )
    }
}

// ==================== PREVIEWS ====================

@Preview(showBackground = true, name = "TTS Configure Screen")
@Composable
fun TtsConfigureScreenPreview() {
    EnclaveTheme {
        TtsConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    ttsProviderEditor =
                        TtsProviderEditorUiState(
                            assetDraft =
                                TtsProviderAssetUi(
                                    displayName = "My Google TTS",
                                    provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.GOOGLE,
                                    voiceName = "Puck",
                                    modelName = "gemini-3.1-flash-tts-preview",
                                ),
                        ),
                ),
            apiKey = "test-key",
            onNavigateBack = {},
            onTtsAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onSaveTtsProvider = {},
            onFetchApiModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
        )
    }
}
