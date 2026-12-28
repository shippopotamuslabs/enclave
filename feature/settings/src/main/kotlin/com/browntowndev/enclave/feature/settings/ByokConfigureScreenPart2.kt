package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold
import com.browntowndev.enclave.domain.model.inference.ApiProvider

internal data class ByokPresetSectionArgs(
    val uiState: SettingsUiState,
    val draftAsset: ApiModelAssetUi,
    val selectedConfig: ApiModelConfigUi,
    val apiKey: String,
    val onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    val onNavigateToCustomHeaders: () -> Unit,
    val onFetchApiModels: () -> Unit,
    val onUpdateModelSearchQuery: (String) -> Unit,
    val onToggleModelProviderFilter: (String) -> Unit,
    val onClearModelProviderFilters: () -> Unit,
    val onUpdateModelSortOption: (ModelSortOption) -> Unit,
    val onShowOpenRouterProvidersSheet: (modelId: String) -> Unit,
)

internal data class ByokCredentialsSectionArgs(
    val uiState: SettingsUiState,
    val draftAsset: ApiModelAssetUi,
    val onApiModelAssetFieldChange: (ApiModelAssetUi) -> Unit,
    val onApiKeyChange: (String) -> Unit,
    val onSelectReusableApiCredential: (String?) -> Unit,
    val onTestApiProviderConnection: () -> Unit,
    val onDeleteVaultCredential: (VaultDeleteRequest) -> Unit,
)

internal fun byokConfigureDerived(uiState: SettingsUiState): ByokConfigureDerived {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ByokConfigureScaffold(byokConfigureScaffoldArgs: ByokConfigureScaffoldArgs) {
    // ENC-1165: a credential save in flight shows progress; the scaffold
    // disables Save from isSaving, so saveEnabled passes through unchanged.
    val isSavingCredentials = byokConfigureScaffoldArgs.uiState.apiProviderEditor.isSavingCredentials
    EnclaveProviderConfigureScaffold(
        title = byokConfigureScaffoldArgs.derived.title,
        saveText = byokSaveTextFor(byokConfigureScaffoldArgs.derived.isSearchMode, byokConfigureScaffoldArgs.derived.isPresetMode),
        saveEnabled = byokConfigureScaffoldArgs.isSaveEnabled,
        isSaving = isSavingCredentials,
        onNavigateBack = byokConfigureScaffoldArgs.onNavigateBack,
        onSave =
            selectSaveAction(
                isSearchMode = byokConfigureScaffoldArgs.derived.isSearchMode,
                isPresetMode = byokConfigureScaffoldArgs.derived.isPresetMode,
                onSaveSearchSettings = byokConfigureScaffoldArgs.callbacks.onSaveSearchSettings,
                onSaveApiModelConfig = byokConfigureScaffoldArgs.callbacks.onSaveApiModelConfig,
                onSaveApiCredentials = byokConfigureScaffoldArgs.callbacks.onSaveApiCredentials,
            ),
        snackbarHostState = byokConfigureScaffoldArgs.snackbarHostState,
    ) {
        ByokConfigureBody(
            derived = byokConfigureScaffoldArgs.derived,
            uiState = byokConfigureScaffoldArgs.uiState,
            apiKey = byokConfigureScaffoldArgs.apiKey,
            searchApiKey = byokConfigureScaffoldArgs.searchApiKey,
            callbacks = byokConfigureScaffoldArgs.callbacks,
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
                byokPresetSectionArgs =
                    ByokPresetSectionArgs(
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
                    ),
            )
        else ->
            ByokCredentialsSection(
                byokCredentialsSectionArgs =
                    ByokCredentialsSectionArgs(
                        uiState = uiState,
                        draftAsset = derived.draftAsset,
                        onApiModelAssetFieldChange = callbacks.onApiModelAssetFieldChange,
                        onApiKeyChange = callbacks.onApiKeyChange,
                        onSelectReusableApiCredential = callbacks.onSelectReusableApiCredential,
                        onTestApiProviderConnection = callbacks.onTestApiProviderConnection,
                        onDeleteVaultCredential = callbacks.onDeleteVaultCredential,
                    ),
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

internal fun isByokSaveEnabled(isByokSaveEnabledArgs: IsByokSaveEnabledArgs): Boolean =
    when {
        isByokSaveEnabledArgs.isSearchMode ->
            isSearchSaveEnabled(
                isByokSaveEnabledArgs.uiState.searchSkillEditor,
                isByokSaveEnabledArgs
                    .searchApiKey,
            )
        isByokSaveEnabledArgs.selectedConfig != null ->
            isPresetSaveEnabled(
                isByokSaveEnabledArgs.uiState
                    .apiProviderEditor,
                isByokSaveEnabledArgs.selectedConfig,
            )
        else ->
            isCredentialsSaveEnabled(
                isByokSaveEnabledArgs.uiState.apiProviderEditor,
                isByokSaveEnabledArgs
                    .draftAsset,
                isByokSaveEnabledArgs.apiKey,
            )
    }

private fun isSearchSaveEnabled(
    editor: SearchSkillEditorUiState,
    searchApiKey: String,
): Boolean = !editor.enabled || editor.tavilyKeyPresent || searchApiKey.isNotBlank()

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
