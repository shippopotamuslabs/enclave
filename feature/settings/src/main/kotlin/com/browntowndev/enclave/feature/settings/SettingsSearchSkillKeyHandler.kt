package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Tavily/Exa key edits for the search skill sheet. Owns the blank-key
 * transient-disable rule and vault-backed key clears; the owning
 * [SettingsSearchDelegate] supplies preference, error, and vault-delete deps.
 */
internal class SettingsSearchSkillKeyHandler(
    private val preferencesUseCases: SettingsPreferencesUseCases,
    private val errorHandler: ViewModelErrorHandler,
    private val deleteSearchVaultCredentialBestEffort: suspend (String?) -> Unit,
) {
    fun onTavilyApiKeyChange(
        currentTavilyApiKey: MutableStateFlow<String>,
        searchSkillState: MutableStateFlow<SearchSkillTransientState>,
        tavilyKeyPresent: Boolean,
        key: String,
    ) {
        applyBlankSearchKeyChange(
            currentKey = currentTavilyApiKey,
            searchSkillState = searchSkillState,
            keyPresent = tavilyKeyPresent,
            key = key,
        )
    }

    fun onTavilyApiKeyChange(
        scope: CoroutineScope,
        currentTavilyApiKey: MutableStateFlow<String>,
        searchSkillState: MutableStateFlow<SearchSkillTransientState>,
        persistedSettings: Flow<SettingsData>,
        key: String,
    ) {
        launchBlankSearchKeyChange(
            scope = scope,
            slot =
                SearchKeySlot(
                    currentKey = currentTavilyApiKey,
                    searchSkillState = searchSkillState,
                    persistedSettings = persistedSettings,
                    keyPresent = { it.tavilyKeyPresent },
                ),
            errorContext =
                SearchKeyErrorContext(
                    handlerTag = "settings.search.tavilyKey.change",
                    devMessage = "Failed to update Tavily API key",
                ),
            key = key,
        )
    }

    fun onClearTavilyApiKey(
        scope: CoroutineScope,
        currentTavilyApiKey: MutableStateFlow<String>,
    ) {
        scope.launch(
            errorHandler.settingsCoroutineExceptionHandler(
                "settings.search.tavilyKey.clear",
                "Failed to clear Tavily API key",
                "Failed to clear search key",
            ),
        ) {
            val previousVaultId = preferencesUseCases.getSettings().first().tavilyVaultCredentialId
            preferencesUseCases.clearTavilyApiKey()
            deleteSearchVaultCredentialBestEffort(previousVaultId)
            currentTavilyApiKey.value = ""
        }
    }

    fun onExaApiKeyChange(
        currentExaApiKey: MutableStateFlow<String>,
        searchSkillState: MutableStateFlow<SearchSkillTransientState>,
        exaKeyPresent: Boolean,
        key: String,
    ) {
        applyBlankSearchKeyChange(
            currentKey = currentExaApiKey,
            searchSkillState = searchSkillState,
            keyPresent = exaKeyPresent,
            key = key,
        )
    }

    fun onExaApiKeyChange(
        scope: CoroutineScope,
        currentExaApiKey: MutableStateFlow<String>,
        searchSkillState: MutableStateFlow<SearchSkillTransientState>,
        persistedSettings: Flow<SettingsData>,
        key: String,
    ) {
        launchBlankSearchKeyChange(
            scope = scope,
            slot =
                SearchKeySlot(
                    currentKey = currentExaApiKey,
                    searchSkillState = searchSkillState,
                    persistedSettings = persistedSettings,
                    keyPresent = { it.exaKeyPresent },
                ),
            errorContext =
                SearchKeyErrorContext(
                    handlerTag = "settings.search.exaKey.change",
                    devMessage = "Failed to update Exa API key",
                ),
            key = key,
        )
    }

    fun onClearExaApiKey(
        scope: CoroutineScope,
        currentExaApiKey: MutableStateFlow<String>,
    ) {
        scope.launch(
            errorHandler.settingsCoroutineExceptionHandler(
                "settings.search.exaKey.clear",
                "Failed to clear Exa API key",
                "Failed to clear search key",
            ),
        ) {
            val previousVaultId = preferencesUseCases.getSettings().first().exaVaultCredentialId
            preferencesUseCases.clearExaApiKey()
            deleteSearchVaultCredentialBestEffort(previousVaultId)
            currentExaApiKey.value = ""
        }
    }

    private fun applyBlankSearchKeyChange(
        currentKey: MutableStateFlow<String>,
        searchSkillState: MutableStateFlow<SearchSkillTransientState>,
        keyPresent: Boolean,
        key: String,
    ) {
        currentKey.value = key
        if (key.isBlank() && !keyPresent) {
            searchSkillState.update { it.copy(enabled = false) }
        }
    }

    private data class SearchKeySlot(
        val currentKey: MutableStateFlow<String>,
        val searchSkillState: MutableStateFlow<SearchSkillTransientState>,
        val persistedSettings: Flow<SettingsData>,
        val keyPresent: (SettingsData) -> Boolean,
    )

    private data class SearchKeyErrorContext(
        val handlerTag: String,
        val devMessage: String,
    )

    private fun launchBlankSearchKeyChange(
        scope: CoroutineScope,
        slot: SearchKeySlot,
        key: String,
        errorContext: SearchKeyErrorContext,
    ) {
        slot.currentKey.value = key
        if (key.isBlank()) {
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    errorContext.handlerTag,
                    errorContext.devMessage,
                    "",
                ),
            ) {
                val persisted = slot.persistedSettings.first()
                val latestKey = slot.currentKey.value
                if (latestKey.isBlank()) {
                    applyBlankSearchKeyChange(
                        currentKey = slot.currentKey,
                        searchSkillState = slot.searchSkillState,
                        keyPresent = slot.keyPresent(persisted),
                        key = latestKey,
                    )
                }
            }
        }
    }
}
