package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.domain.model.config.isValidOptionalHttpsBaseUrl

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

internal fun isCredentialsSaveEnabled(
    editor: ApiProviderEditorUiState,
    draftAsset: ApiModelAssetUi,
    apiKey: String,
): Boolean {
    val hasCredential =
        apiKey.isNotBlank() ||
            editor.selectedReusableCredential != null ||
            draftAsset.credentialsId.isNotEmpty()
    val baseUrlValid = isValidOptionalHttpsBaseUrl(draftAsset.baseUrl)
    return draftAsset.displayName.isNotBlank() && hasCredential && baseUrlValid
}
