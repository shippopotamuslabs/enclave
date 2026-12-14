package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiKeyWithReuseSection
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.ModelSelectionField
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.collect
import com.browntowndev.enclave.core.ui.component.byok.MediaConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.isMediaProviderSaveEnabled

@Composable
internal fun MediaConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val editorState by viewModel.mediaProviderEditorState.collectAsStateWithLifecycle()
    val apiSheetState by viewModel.apiProvidersSheetState.collectAsStateWithLifecycle()
    val mediaSheetState by viewModel.mediaProvidersSheetState.collectAsStateWithLifecycle()
    val ttsSheetState by viewModel.ttsProvidersSheetState.collectAsStateWithLifecycle()
    val apiKey by viewModel.currentApiKeyState.collectAsStateWithLifecycle()
    // ENC-880 stitch: this destination renders only these slices.
    val uiState =
        SettingsUiState().withSettingsSlices(
            apiProvidersSheetState = apiSheetState,
            ttsProvidersSheetState = ttsSheetState,
            mediaProvidersSheetState = mediaSheetState,
            mediaProviderEditorState = editorState,
            currentApiKeyState = apiKey,
        )
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val handleBack: () -> Unit = {
        viewModel.onBackToMediaList()
        onNavigateBack()
    }

    MediaConfigureScreen(
        uiState = uiState,
        apiKey = apiKey,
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

    ProviderConfigureScaffold(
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
