package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId

@Composable
internal fun LiveVoiceConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: LiveVoiceConfigureViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = rememberSettingsSnackbarHostState(viewModel)

    val handleBack: () -> Unit = {
        viewModel.onBackToLiveVoiceList()
        onNavigateBack()
    }

    LiveVoiceConfigureScreen(
        uiState = uiState,
        apiKey = uiState.currentApiKey,
        onNavigateBack = handleBack,
        onLiveVoiceAssetFieldChange = viewModel::onLiveVoiceAssetFieldChange,
        onApiKeyChange = viewModel::onApiKeyChange,
        onSelectReusableApiCredential = viewModel::onSelectReusableLiveVoiceApiCredential,
        onSaveLiveVoiceProvider = {
            viewModel.onSaveLiveVoiceProvider(onSuccess = {
                viewModel.onBackToLiveVoiceList()
                onNavigateBack()
            })
        },
        onFetchLiveVoiceModels = viewModel::onFetchLiveVoiceModels,
        onUpdateModelSearchQuery = viewModel::onUpdateLiveVoiceModelSearchQuery,
        onToggleModelProviderFilter = viewModel::onToggleLiveVoiceModelProviderFilter,
        onClearModelProviderFilters = viewModel::onClearLiveVoiceModelProviderFilters,
        onUpdateModelSortOption = viewModel::onUpdateLiveVoiceModelSortOption,
        snackbarHostState = snackbarHostState,
    )
}

@Composable
internal fun TtsConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: TtsConfigureViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = rememberSettingsSnackbarHostState(viewModel)

    val handleBack: () -> Unit = {
        viewModel.onBackToTtsList()
        onNavigateBack()
    }

    TtsConfigureScreen(
        uiState = uiState,
        apiKey = uiState.currentApiKey,
        onNavigateBack = handleBack,
        onTtsAssetFieldChange = viewModel::onTtsAssetFieldChange,
        onApiKeyChange = viewModel::onApiKeyChange,
        onSelectReusableApiCredential = viewModel::onSelectReusableTtsApiCredential,
        onSaveTtsProvider = {
            viewModel.onSaveTtsProvider(onSuccess = {
                viewModel.onBackToTtsList()
                onNavigateBack()
            })
        },
        onFetchApiModels = viewModel::onFetchTtsModels,
        onUpdateModelSearchQuery = viewModel::onUpdateTtsModelSearchQuery,
        onToggleModelProviderFilter = viewModel::onToggleTtsModelProviderFilter,
        onClearModelProviderFilters = viewModel::onClearTtsModelProviderFilters,
        onUpdateModelSortOption = viewModel::onUpdateTtsModelSortOption,
        snackbarHostState = snackbarHostState,
    )
}

@Composable
internal fun ByokConfigureRoute(
    onNavigateBack: () -> Unit,
    onNavigateToCustomHeaders: () -> Unit,
    viewModel: ByokConfigureViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = rememberSettingsSnackbarHostState(viewModel)

    val handleBack = byokHandleBack(viewModel, onNavigateBack)

    ByokConfigureScreen(
        uiState = uiState,
        apiKey = uiState.currentApiKey,
        searchApiKey = uiState.searchSkillEditor.currentTavilyApiKey,
        onNavigateBack = handleBack,
        onNavigateToCustomHeaders = onNavigateToCustomHeaders,
        onApiModelAssetFieldChange = viewModel::onApiModelAssetFieldChange,
        onApiModelConfigFieldChange = viewModel::onApiModelConfigFieldChange,
        onApiKeyChange = viewModel::onApiKeyChange,
        onSearchEnabledChange = viewModel.onSearchEnabledChange,
        onSearchApiKeyChange = viewModel::onTavilyApiKeyChange,
        onClearSearchApiKey = viewModel.onClearTavilyApiKey,
        onSelectReusableApiCredential = viewModel::onSelectReusableApiCredential,
        onFetchApiModels = viewModel.onFetchApiModels,
        onTestApiProviderConnection = viewModel.onTestApiProviderConnection,
        onUpdateModelSearchQuery = viewModel.onUpdateModelSearchQuery,
        onToggleModelProviderFilter = viewModel.onToggleModelProviderFilter,
        onClearModelProviderFilters = viewModel.onClearModelProviderFilters,
        onUpdateModelSortOption = viewModel.onUpdateModelSortOption,
        onShowOpenRouterProvidersSheet = byokShowOpenRouterSheet(viewModel),
        onDismissOpenRouterProvidersSheet = {
            viewModel.onShowOpenRouterProvidersSheet(show = false)
        },
        onSaveApiCredentials = byokSaveCredentialsAction(viewModel, onNavigateBack),
        onSaveApiModelConfig = byokSaveConfigAction(viewModel, onNavigateBack),
        onSaveSearchSettings = byokSaveSearchAction(viewModel, onNavigateBack),
        onDeleteVaultCredential =
            byokDeleteVaultCredentialAction(viewModel, onNavigateBack) {
                uiState.apiProviderEditor.assetDraft
                    ?.credentialsId
                    .orEmpty()
            },
        snackbarHostState = snackbarHostState,
    )
}

private fun byokHandleBack(
    viewModel: ByokConfigureViewModel,
    onNavigateBack: () -> Unit,
): () -> Unit =
    {
        viewModel.onBackToByokList()
        onNavigateBack()
    }

// ENC-1168: the endpoints leg is deleted, so the sheet action only
// carries the model id through the (show=true) open call.
private fun byokShowOpenRouterSheet(viewModel: ByokConfigureViewModel): (modelId: String) -> Unit =
    { modelId ->
        viewModel.onShowOpenRouterProvidersSheet(show = true, modelId = modelId)
    }

private fun byokSaveCredentialsAction(
    viewModel: ByokConfigureViewModel,
    onNavigateBack: () -> Unit,
): () -> Unit =
    {
        viewModel.onSaveApiCredentials(onSuccess = { _, createdPreset ->
            if (createdPreset == null) {
                viewModel.onBackToByokList()
                onNavigateBack()
            }
        })
    }

private fun byokSaveConfigAction(
    viewModel: ByokConfigureViewModel,
    onNavigateBack: () -> Unit,
): () -> Unit =
    {
        viewModel.onSaveApiModelConfig(onSuccess = {
            viewModel.onBackToByokList()
            onNavigateBack()
        })
    }

private fun byokSaveSearchAction(
    viewModel: ByokConfigureViewModel,
    onNavigateBack: () -> Unit,
): () -> Unit =
    {
        viewModel.onSaveSearchSkillSettings(onSuccess = {
            viewModel.onBackToByokList()
            onNavigateBack()
        })
    }

private fun byokDeleteVaultCredentialAction(
    viewModel: ByokConfigureViewModel,
    onNavigateBack: () -> Unit,
    getCredentialsId: () -> String,
): (String) -> Unit =
    { vaultCredentialId ->
        viewModel.onDeleteVaultedApiModelAsset(
            ApiCredentialsId(getCredentialsId()),
            vaultCredentialId,
        ) {
            viewModel.onBackToByokList()
            onNavigateBack()
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
// ENC-943 (LongParameterList, 25 params): Compose hoisting: parameters are this composable's state/callback surface; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun ByokConfigureScreen(
    uiState: SettingsUiState,
    apiKey: String,
    searchApiKey: String,
    onNavigateBack: () -> Unit,
    onNavigateToCustomHeaders: () -> Unit,
    onApiModelAssetFieldChange: (ApiModelAssetUi) -> Unit,
    onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSearchEnabledChange: (Boolean) -> Unit,
    onSearchApiKeyChange: (String) -> Unit,
    onClearSearchApiKey: () -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    onFetchApiModels: () -> Unit,
    onTestApiProviderConnection: () -> Unit,
    onUpdateModelSearchQuery: (String) -> Unit,
    onToggleModelProviderFilter: (String) -> Unit,
    onClearModelProviderFilters: () -> Unit,
    onUpdateModelSortOption: (ModelSortOption) -> Unit,
    onShowOpenRouterProvidersSheet: (modelId: String) -> Unit = {},
    onDismissOpenRouterProvidersSheet: () -> Unit = {},
    onSaveApiCredentials: () -> Unit,
    onSaveApiModelConfig: () -> Unit,
    onSaveSearchSettings: () -> Unit,
    onDeleteVaultCredential: (String) -> Unit = {},
    snackbarHostState: SnackbarHostState = SnackbarHostState(),
) {
    val derived = byokConfigureDerived(uiState)
    val isSaveEnabled =
        isByokSaveEnabled(
            isByokSaveEnabledArgs =
                IsByokSaveEnabledArgs(
                    uiState = uiState,
                    searchApiKey = searchApiKey,
                    apiKey = apiKey,
                    draftAsset = derived.draftAsset,
                    selectedConfig = derived.selectedConfig,
                    isSearchMode = derived.isSearchMode,
                ),
        )
    val callbacks =
        ByokConfigureCallbacks(
            onApiModelAssetFieldChange = onApiModelAssetFieldChange,
            onApiModelConfigFieldChange = onApiModelConfigFieldChange,
            onApiKeyChange = onApiKeyChange,
            onSearchEnabledChange = onSearchEnabledChange,
            onSearchApiKeyChange = onSearchApiKeyChange,
            onClearSearchApiKey = onClearSearchApiKey,
            onSelectReusableApiCredential = onSelectReusableApiCredential,
            onTestApiProviderConnection = onTestApiProviderConnection,
            onDeleteVaultCredential = onDeleteVaultCredential,
            onNavigateToCustomHeaders = onNavigateToCustomHeaders,
            onFetchApiModels = onFetchApiModels,
            onUpdateModelSearchQuery = onUpdateModelSearchQuery,
            onToggleModelProviderFilter = onToggleModelProviderFilter,
            onClearModelProviderFilters = onClearModelProviderFilters,
            onUpdateModelSortOption = onUpdateModelSortOption,
            onShowOpenRouterProvidersSheet = onShowOpenRouterProvidersSheet,
            onSaveSearchSettings = onSaveSearchSettings,
            onSaveApiModelConfig = onSaveApiModelConfig,
            onSaveApiCredentials = onSaveApiCredentials,
        )

    ByokConfigureScaffold(
        byokConfigureScaffoldArgs =
            ByokConfigureScaffoldArgs(
                derived = derived,
                isSaveEnabled = isSaveEnabled,
                uiState = uiState,
                apiKey = apiKey,
                searchApiKey = searchApiKey,
                callbacks = callbacks,
                onNavigateBack = onNavigateBack,
                snackbarHostState = snackbarHostState,
            ),
    )

    OpenRouterSheetSection(
        uiState = uiState,
        selectedConfig = derived.selectedConfig,
        onApiModelConfigFieldChange = onApiModelConfigFieldChange,
        onDismissOpenRouterProvidersSheet = onDismissOpenRouterProvidersSheet,
    )
}

internal data class ByokConfigureDerived(
    val isSearchMode: Boolean,
    val isPresetMode: Boolean,
    val selectedConfig: ApiModelConfigUi?,
    val title: String,
    val draftAsset: ApiModelAssetUi,
)

// ENC-943 (LongParameterList, 19 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class ByokConfigureCallbacks(
    val onApiModelAssetFieldChange: (ApiModelAssetUi) -> Unit,
    val onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    val onApiKeyChange: (String) -> Unit,
    val onSearchEnabledChange: (Boolean) -> Unit,
    val onSearchApiKeyChange: (String) -> Unit,
    val onClearSearchApiKey: () -> Unit,
    val onSelectReusableApiCredential: (String?) -> Unit,
    val onTestApiProviderConnection: () -> Unit,
    val onDeleteVaultCredential: (String) -> Unit,
    val onNavigateToCustomHeaders: () -> Unit,
    val onFetchApiModels: () -> Unit,
    val onUpdateModelSearchQuery: (String) -> Unit,
    val onToggleModelProviderFilter: (String) -> Unit,
    val onClearModelProviderFilters: () -> Unit,
    val onUpdateModelSortOption: (ModelSortOption) -> Unit,
    val onShowOpenRouterProvidersSheet: (modelId: String) -> Unit,
    val onSaveSearchSettings: () -> Unit,
    val onSaveApiModelConfig: () -> Unit,
    val onSaveApiCredentials: () -> Unit,
)

internal data class ByokConfigureScaffoldArgs(
    val derived: ByokConfigureDerived,
    val isSaveEnabled: Boolean,
    val uiState: SettingsUiState,
    val apiKey: String,
    val searchApiKey: String,
    val callbacks: ByokConfigureCallbacks,
    val onNavigateBack: () -> Unit,
    val snackbarHostState: SnackbarHostState,
)

internal data class IsByokSaveEnabledArgs(
    val uiState: SettingsUiState,
    val searchApiKey: String,
    val apiKey: String,
    val draftAsset: ApiModelAssetUi,
    val selectedConfig: ApiModelConfigUi?,
    val isSearchMode: Boolean,
)
