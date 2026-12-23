package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiKeyWithReuseSection
import com.browntowndev.enclave.core.ui.component.byok.ModelSelectionBottomSheet
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.component.enclave.enclaveOutlinedTextFieldColors
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.core.ui.component.byok.TtsConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.isTtsProviderSaveEnabled
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold

// ENC-943 (LongParameterList): Compose hoisting: parameters are this composable's state/callback surface.
@Suppress("LongParameterList", "CyclomaticComplexMethod")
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
