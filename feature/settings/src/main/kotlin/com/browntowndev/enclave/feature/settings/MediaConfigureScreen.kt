package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.MediaConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.isMediaProviderSaveEnabled
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Composable
internal fun MediaConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: MediaConfigureViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = rememberSettingsSnackbarHostState(viewModel)

    val handleBack: () -> Unit = {
        viewModel.onBackToMediaList()
        onNavigateBack()
    }

    MediaConfigureScreen(
        uiState = uiState,
        apiKey = uiState.currentApiKey,
        onNavigateBack = handleBack,
        onMediaAssetFieldChange = viewModel::onMediaAssetFieldChange,
        onApiKeyChange = viewModel::onApiKeyChange,
        onSelectReusableApiCredential = viewModel::onSelectReusableMediaApiCredential,
        onFetchMediaModels = viewModel::onFetchMediaModels,
        onUpdateModelSearchQuery = viewModel::onUpdateMediaModelSearchQuery,
        onToggleModelProviderFilter = viewModel::onToggleMediaModelProviderFilter,
        onClearModelProviderFilters = viewModel::onClearMediaModelProviderFilters,
        onUpdateModelSortOption = viewModel::onUpdateMediaModelSortOption,
        onSaveMediaProvider = {
            viewModel.onSaveMediaProvider(onSuccess = {
                viewModel.onBackToMediaList()
                onNavigateBack()
            })
        },
        snackbarHostState = snackbarHostState,
    )
}

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaConfigureScreen(
    uiState: SettingsUiState,
    apiKey: String,
    onNavigateBack: () -> Unit,
    onMediaAssetFieldChange: (MediaProviderAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    onFetchMediaModels: () -> Unit,
    onUpdateModelSearchQuery: (String) -> Unit,
    onToggleModelProviderFilter: (String) -> Unit,
    onClearModelProviderFilters: () -> Unit,
    onUpdateModelSortOption: (ModelSortOption) -> Unit,
    onSaveMediaProvider: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val draft = uiState.mediaProviderEditor.assetDraft ?: MediaProviderAssetUi()
    val isKeySaved = uiState.mediaProviderEditor.selectedReusableCredential != null || draft.id.isNotEmpty()

    val isSaveEnabled =
        isMediaProviderSaveEnabled(
            displayName = draft.displayName,
            modelName = draft.modelName,
            capability = draft.capability.toDomain(),
            tasks = draft.tasks.map { it.toDomain() }.toSet(),
            apiKeyPresent = apiKey.isNotBlank() || isKeySaved,
        )

    EnclaveProviderConfigureScaffold(
        title = "Media Generation Models",
        saveText = "Save Media Provider",
        saveEnabled = isSaveEnabled,
        onNavigateBack = onNavigateBack,
        onSave = onSaveMediaProvider,
        snackbarHostState = snackbarHostState,
    ) {
        MediaConfigurationForm(
            draft = draft,
            discovery = uiState.mediaProviderEditor.discovery,
            reusableCredentials =
                reusableCredentialsForProvider(
                    provider = draft.provider,
                    apiAssets = uiState.apiProvidersSheet.assets,
                    mediaAssets = uiState.mediaProvidersSheet.assets,
                    ttsAssets = uiState.ttsProvidersSheet.assets,
                    excludeMediaProviderId = draft.id.takeIf { it.isNotEmpty() },
                ),
            selectedReusableCredential = uiState.mediaProviderEditor.selectedReusableCredential,
            apiKey = apiKey,
            onAssetChange = onMediaAssetFieldChange,
            onApiKeyChange = onApiKeyChange,
            onSelectReusableApiCredential = onSelectReusableApiCredential,
            discoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = onFetchMediaModels,
                    onUpdateSearchQuery = onUpdateModelSearchQuery,
                    onToggleProviderFilter = onToggleModelProviderFilter,
                    onClearProviderFilters = onClearModelProviderFilters,
                    onUpdateSortOption = onUpdateModelSortOption,
                ),
        )
    }
}

@Preview(showBackground = true, name = "Media Configure Screen")
@Composable
fun MediaConfigureScreenPreview() {
    EnclaveTheme {
        MediaConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    mediaProviderEditor =
                        MediaProviderEditorUiState(
                            assetDraft =
                                MediaProviderAssetUi(
                                    provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENAI,
                                    capability = MediaCapabilityUi.IMAGE,
                                ),
                        ),
                ),
            apiKey = "",
            onNavigateBack = {},
            onMediaAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onFetchMediaModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
            onSaveMediaProvider = {},
        )
    }
}
