package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.CredentialsConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterProvidersBottomSheet
import com.browntowndev.enclave.core.ui.component.byok.PresetConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.inference.ApiProvider

@Composable
internal fun LiveVoiceConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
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
    viewModel: SettingsViewModel = hiltViewModel(),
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
    viewModel: SettingsViewModel = hiltViewModel(),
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
        onSearchEnabledChange = viewModel::onSearchEnabledChange,
        onSearchApiKeyChange = viewModel::onTavilyApiKeyChange,
        onClearSearchApiKey = viewModel::onClearTavilyApiKey,
        onSelectReusableApiCredential = viewModel::onSelectReusableApiCredential,
        onFetchApiModels = viewModel::onFetchApiModels,
        onTestApiProviderConnection = viewModel::onTestApiProviderConnection,
        onUpdateModelSearchQuery = viewModel::onUpdateModelSearchQuery,
        onToggleModelProviderFilter = viewModel::onToggleModelProviderFilter,
        onClearModelProviderFilters = viewModel::onClearModelProviderFilters,
        onUpdateModelSortOption = viewModel::onUpdateModelSortOption,
        onShowOpenRouterProvidersSheet = byokShowOpenRouterSheet(viewModel) { uiState.currentApiKey },
        onDismissOpenRouterProvidersSheet = {
            viewModel.onShowOpenRouterProvidersSheet(show = false)
        },
        onSaveApiCredentials = byokSaveCredentialsAction(viewModel, onNavigateBack),
        onSaveApiModelConfig = byokSaveConfigAction(viewModel, onNavigateBack),
        onSaveSearchSettings = byokSaveSearchAction(viewModel, onNavigateBack),
        onDeleteVaultCredential =
            byokDeleteVaultCredentialAction(viewModel, onNavigateBack) {
                uiState.apiProviderEditor.assetDraft?.credentialsId.orEmpty()
            },
        snackbarHostState = snackbarHostState,
    )
}

private fun byokHandleBack(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
): () -> Unit = {
    viewModel.onBackToByokList()
    onNavigateBack()
}

private fun byokShowOpenRouterSheet(
    viewModel: SettingsViewModel,
    getCurrentApiKey: () -> String,
): (modelId: String, credentialAlias: String?, baseUrl: String?) -> Unit = { modelId, credentialAlias, baseUrl ->
    viewModel.onShowOpenRouterProvidersSheet(
        show = true,
        modelId = modelId,
        currentApiKey = getCurrentApiKey(),
        credentialAlias = credentialAlias,
        baseUrl = baseUrl,
    )
}

private fun byokSaveCredentialsAction(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
): () -> Unit = {
    viewModel.onSaveApiCredentials(onSuccess = { _, createdPreset ->
        if (createdPreset == null) {
            viewModel.onBackToByokList()
            onNavigateBack()
        }
    })
}

private fun byokSaveConfigAction(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
): () -> Unit = {
    viewModel.onSaveApiModelConfig(onSuccess = {
        viewModel.onBackToByokList()
        onNavigateBack()
    })
}

private fun byokSaveSearchAction(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
): () -> Unit = {
    viewModel.onSaveSearchSkillSettings(onSuccess = {
        viewModel.onBackToByokList()
        onNavigateBack()
    })
}

private fun byokDeleteVaultCredentialAction(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    getCredentialsId: () -> String,
): (String) -> Unit = { vaultCredentialId ->
    viewModel.onDeleteVaultedApiModelAsset(
        ApiCredentialsId(getCredentialsId()),
        vaultCredentialId,
    ) {
        viewModel.onBackToByokList()
        onNavigateBack()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList", "CyclomaticComplexMethod")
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
    onShowOpenRouterProvidersSheet: (modelId: String, credentialAlias: String?, baseUrl: String?) -> Unit = { _, _, _ -> },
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
            uiState = uiState,
            searchApiKey = searchApiKey,
            apiKey = apiKey,
            draftAsset = derived.draftAsset,
            selectedConfig = derived.selectedConfig,
            isSearchMode = derived.isSearchMode,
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
        derived = derived,
        isSaveEnabled = isSaveEnabled,
        uiState = uiState,
        apiKey = apiKey,
        searchApiKey = searchApiKey,
        callbacks = callbacks,
        onNavigateBack = onNavigateBack,
        snackbarHostState = snackbarHostState,
    )

    OpenRouterSheetSection(
        uiState = uiState,
        selectedConfig = derived.selectedConfig,
        onApiModelConfigFieldChange = onApiModelConfigFieldChange,
        onDismissOpenRouterProvidersSheet = onDismissOpenRouterProvidersSheet,
    )
}

private data class ByokConfigureDerived(
    val isSearchMode: Boolean,
    val isPresetMode: Boolean,
    val selectedConfig: ApiModelConfigUi?,
    val title: String,
    val draftAsset: ApiModelAssetUi,
)

private fun byokConfigureDerived(uiState: SettingsUiState): ByokConfigureDerived {
    val isSearchMode = uiState.searchSkillEditor.isEditing
    val isPresetMode = uiState.apiProviderEditor.presetDraft != null
    return ByokConfigureDerived(
        isSearchMode = isSearchMode,
        isPresetMode = isPresetMode,
        selectedConfig = uiState.apiProviderEditor.presetDraft,
        title = byokTitleFor(isSearchMode, isPresetMode),
        draftAsset = draftAssetFor(uiState),
    )
}

private class ByokConfigureCallbacks(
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
    val onShowOpenRouterProvidersSheet: (modelId: String, credentialAlias: String?, baseUrl: String?) -> Unit,
    val onSaveSearchSettings: () -> Unit,
    val onSaveApiModelConfig: () -> Unit,
    val onSaveApiCredentials: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ByokConfigureScaffold(
    derived: ByokConfigureDerived,
    isSaveEnabled: Boolean,
    uiState: SettingsUiState,
    apiKey: String,
    searchApiKey: String,
    callbacks: ByokConfigureCallbacks,
    onNavigateBack: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    EnclaveProviderConfigureScaffold(
        title = derived.title,
        saveText = byokSaveTextFor(derived.isSearchMode, derived.isPresetMode),
        saveEnabled = isSaveEnabled,
        onNavigateBack = onNavigateBack,
        onSave =
            selectSaveAction(
                isSearchMode = derived.isSearchMode,
                isPresetMode = derived.isPresetMode,
                onSaveSearchSettings = callbacks.onSaveSearchSettings,
                onSaveApiModelConfig = callbacks.onSaveApiModelConfig,
                onSaveApiCredentials = callbacks.onSaveApiCredentials,
            ),
        snackbarHostState = snackbarHostState,
    ) {
        ByokConfigureBody(
            derived = derived,
            uiState = uiState,
            apiKey = apiKey,
            searchApiKey = searchApiKey,
            callbacks = callbacks,
        )
    }
}

@Composable
private fun ByokConfigureBody(
    derived: ByokConfigureDerived,
    uiState: SettingsUiState,
    apiKey: String,
    searchApiKey: String,
    callbacks: ByokConfigureCallbacks,
) {
    val selectedConfig = derived.selectedConfig
    when {
        derived.isSearchMode ->
            SearchSkillConfigurationForm(
                state = uiState.searchSkillEditor,
                apiKey = searchApiKey,
                onEnabledChange = callbacks.onSearchEnabledChange,
                onApiKeyChange = callbacks.onSearchApiKeyChange,
                onClearSavedKey = callbacks.onClearSearchApiKey,
                isSignedIn = uiState.home.auth is AuthStateUi.Authenticated,
            )
        selectedConfig != null ->
            ByokPresetSection(
                uiState = uiState,
                draftAsset = derived.draftAsset,
                selectedConfig = selectedConfig,
                apiKey = apiKey,
                onApiModelConfigFieldChange = callbacks.onApiModelConfigFieldChange,
                onNavigateToCustomHeaders = callbacks.onNavigateToCustomHeaders,
                onFetchApiModels = callbacks.onFetchApiModels,
                onUpdateModelSearchQuery = callbacks.onUpdateModelSearchQuery,
                onToggleModelProviderFilter = callbacks.onToggleModelProviderFilter,
                onClearModelProviderFilters = callbacks.onClearModelProviderFilters,
                onUpdateModelSortOption = callbacks.onUpdateModelSortOption,
                onShowOpenRouterProvidersSheet = callbacks.onShowOpenRouterProvidersSheet,
            )
        else ->
            ByokCredentialsSection(
                uiState = uiState,
                draftAsset = derived.draftAsset,
                onApiModelAssetFieldChange = callbacks.onApiModelAssetFieldChange,
                onApiKeyChange = callbacks.onApiKeyChange,
                onSelectReusableApiCredential = callbacks.onSelectReusableApiCredential,
                onTestApiProviderConnection = callbacks.onTestApiProviderConnection,
                onDeleteVaultCredential = callbacks.onDeleteVaultCredential,
            )
    }
}

private fun byokTitleFor(
    isSearchMode: Boolean,
    isPresetMode: Boolean,
): String =
    when {
        isSearchMode -> "Web Search"
        isPresetMode -> "Configure Preset"
        else -> "Provider Credentials"
    }

private fun byokSaveTextFor(
    isSearchMode: Boolean,
    isPresetMode: Boolean,
): String =
    when {
        isSearchMode -> "Save Search Settings"
        isPresetMode -> "Save Preset"
        else -> "Save Credentials"
    }

private fun selectSaveAction(
    isSearchMode: Boolean,
    isPresetMode: Boolean,
    onSaveSearchSettings: () -> Unit,
    onSaveApiModelConfig: () -> Unit,
    onSaveApiCredentials: () -> Unit,
): () -> Unit =
    when {
        isSearchMode -> onSaveSearchSettings
        isPresetMode -> onSaveApiModelConfig
        else -> onSaveApiCredentials
    }

private fun draftAssetFor(uiState: SettingsUiState): ApiModelAssetUi =
    uiState.apiProviderEditor.assetDraft ?: ApiModelAssetUi(
        credentialsId = "",
        displayName = "",
        provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.ANTHROPIC,
        baseUrl = ApiProvider.ANTHROPIC.defaultBaseUrl(),
        credentialAlias = "",
        configurations = emptyList(),
    )

private fun isByokSaveEnabled(
    uiState: SettingsUiState,
    searchApiKey: String,
    apiKey: String,
    draftAsset: ApiModelAssetUi,
    selectedConfig: ApiModelConfigUi?,
    isSearchMode: Boolean,
): Boolean =
    when {
        isSearchMode -> isSearchSaveEnabled(uiState.searchSkillEditor, searchApiKey)
        selectedConfig != null -> isPresetSaveEnabled(uiState.apiProviderEditor, selectedConfig)
        else -> isCredentialsSaveEnabled(uiState.apiProviderEditor, draftAsset, apiKey)
    }

private fun isSearchSaveEnabled(
    editor: SearchSkillEditorUiState,
    searchApiKey: String,
): Boolean =
    !editor.enabled || editor.tavilyKeyPresent || searchApiKey.isNotBlank()

private fun isPresetSaveEnabled(
    editor: ApiProviderEditorUiState,
    selectedConfig: ApiModelConfigUi,
): Boolean {
    val parameterSupport = editor.parameterSupport
    val maxTokensValid = !parameterSupport.supportsMaxTokens || selectedConfig.maxTokens.isNotBlank()
    val topKValid = !parameterSupport.supportsTopK || selectedConfig.topK.isNotBlank()
    val basicsValid =
        selectedConfig.displayName.isNotBlank() &&
            selectedConfig.modelId.isNotBlank() &&
            selectedConfig.contextWindow.isNotBlank()
    return basicsValid && maxTokensValid && topKValid
}

private fun isCredentialsSaveEnabled(
    editor: ApiProviderEditorUiState,
    draftAsset: ApiModelAssetUi,
    apiKey: String,
): Boolean {
    val hasCredential =
        apiKey.isNotBlank() ||
            editor.selectedReusableCredential != null ||
            draftAsset.credentialsId.isNotEmpty()
    return draftAsset.displayName.isNotBlank() && hasCredential
}

private fun canFetchModelsFor(
    uiState: SettingsUiState,
    apiKey: String,
    draftAsset: ApiModelAssetUi,
): Boolean {
    val hasStoredCredential =
        apiKey.isNotBlank() ||
            draftAsset.credentialsId.isNotEmpty() ||
            uiState.apiProviderEditor.selectedReusableCredential != null
    return !uiState.apiProviderEditor.discovery.isLoading && hasStoredCredential
}

private fun openRouterRequestFor(
    uiState: SettingsUiState,
    draftAsset: ApiModelAssetUi,
    selectedConfig: ApiModelConfigUi,
): Triple<String, String?, String?>? {
    if (selectedConfig.modelId.isBlank()) return null
    val credentialAlias =
        uiState.apiProviderEditor.selectedReusableCredential?.credentialAlias
            ?: draftAsset.credentialAlias.takeIf { it.isNotBlank() }
    return Triple(selectedConfig.modelId, credentialAlias, draftAsset.baseUrl)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ByokPresetSection(
    uiState: SettingsUiState,
    draftAsset: ApiModelAssetUi,
    selectedConfig: ApiModelConfigUi,
    apiKey: String,
    onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    onNavigateToCustomHeaders: () -> Unit,
    onFetchApiModels: () -> Unit,
    onUpdateModelSearchQuery: (String) -> Unit,
    onToggleModelProviderFilter: (String) -> Unit,
    onClearModelProviderFilters: () -> Unit,
    onUpdateModelSortOption: (ModelSortOption) -> Unit,
    onShowOpenRouterProvidersSheet: (modelId: String, credentialAlias: String?, baseUrl: String?) -> Unit,
) {
    PresetConfigurationForm(
        provider = draftAsset.provider,
        parameterSupport = uiState.apiProviderEditor.parameterSupport,
        config = selectedConfig,
        selectedModelMetadata =
            uiState.apiProviderEditor.discovery.models.find {
                it.modelId == selectedConfig.modelId
            },
        discovery = uiState.apiProviderEditor.discovery,
        canFetchModels = canFetchModelsFor(uiState, apiKey, draftAsset),
        onConfigChange = onApiModelConfigFieldChange,
        onNavigateToCustomHeaders = onNavigateToCustomHeaders,
        discoveryCallbacks =
            ModelDiscoveryFieldCallbacks(
                onFetchModels = onFetchApiModels,
                onUpdateSearchQuery = onUpdateModelSearchQuery,
                onToggleProviderFilter = onToggleModelProviderFilter,
                onClearProviderFilters = onClearModelProviderFilters,
                onUpdateSortOption = onUpdateModelSortOption,
            ),
        onShowOpenRouterProvidersSheet = {
            openRouterRequestFor(uiState, draftAsset, selectedConfig)?.let { request ->
                onShowOpenRouterProvidersSheet(request.first, request.second, request.third)
            }
        },
    )
}

@Composable
private fun ByokCredentialsSection(
    uiState: SettingsUiState,
    draftAsset: ApiModelAssetUi,
    onApiModelAssetFieldChange: (ApiModelAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    onTestApiProviderConnection: () -> Unit,
    onDeleteVaultCredential: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CredentialsConfigurationForm(
            asset = draftAsset,
            reusableCredentials =
                reusableCredentialsForProvider(
                    provider = draftAsset.provider,
                    apiAssets = uiState.apiProvidersSheet.assets,
                    mediaAssets = uiState.mediaProvidersSheet.assets,
                    ttsAssets = uiState.ttsProvidersSheet.assets,
                    excludeApiCredentialsId = draftAsset.credentialsId.takeIf { it.isNotEmpty() },
                ),
            selectedReusableCredential = uiState.apiProviderEditor.selectedReusableCredential,
            apiKey = uiState.currentApiKey,
            connectionTestStatus = uiState.apiProviderEditor.connectionTestStatus,
            onAssetChange = onApiModelAssetFieldChange,
            onApiKeyChange = onApiKeyChange,
            onSelectReusableCredential = onSelectReusableApiCredential,
            onTestConnection = onTestApiProviderConnection,
            baseUrlEnabled = !uiState.apiProviderEditor.vaultEnrollmentApplies,
        )
        uiState.apiProviderEditor.vaultSaveError?.let { message ->
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.error,
            )
        }
        draftAsset.byokVaultCredentialId?.let { vaultCredentialId ->
            Text(
                text = BYOK_VAULT_STORED_NOTE,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            EnclaveTextButton(
                text = BYOK_VAULT_DELETE_LABEL,
                onClick = { onDeleteVaultCredential(vaultCredentialId) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenRouterSheetSection(
    uiState: SettingsUiState,
    selectedConfig: ApiModelConfigUi?,
    onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    onDismissOpenRouterProvidersSheet: () -> Unit,
) {
    if (!uiState.apiProviderEditor.isOpenRouterProvidersSheetOpen || selectedConfig == null) return
    OpenRouterProvidersBottomSheet(
        openRouterEndpointsState = uiState.apiProviderEditor.openRouterEndpointsState,
        selectedPreferredProvider = selectedConfig.openRouterRouting.preferredProvider,
        onSelectPreferredProvider = { providerSlug ->
            onApiModelConfigFieldChange(
                selectedConfig.copy(
                    openRouterRouting = updatedRouting(selectedConfig, providerSlug),
                ),
            )
        },
        onDismissRequest = onDismissOpenRouterProvidersSheet,
    )
}

private fun updatedRouting(
    selectedConfig: ApiModelConfigUi,
    providerSlug: String?,
): com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi =
    if (providerSlug.isNullOrBlank()) {
        selectedConfig.openRouterRouting.copy(
            preferredProvider = null,
            allowFallbacks = true,
        )
    } else {
        selectedConfig.openRouterRouting.copy(
            preferredProvider = providerSlug,
            allowFallbacks = false,
        )
    }
