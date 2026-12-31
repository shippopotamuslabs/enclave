// ENC-1060 (TooManyFunctions, 12 functions): Search skill key-change surface; grouping rejected: extracting would scatter this cohesive surface across files callers must reach through.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun SettingsSearchDelegate.onSearchEnabledChange(
    searchSkillState: MutableStateFlow<SearchSkillTransientState>,
    enabled: Boolean,
) {
    searchSkillState.update { it.copy(enabled = enabled) }
}

internal fun SettingsSearchDelegate.onTavilyApiKeyChange(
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

internal fun SettingsSearchDelegate.onTavilyApiKeyChange(
    scope: CoroutineScope,
    currentTavilyApiKey: MutableStateFlow<String>,
    searchSkillState: MutableStateFlow<SearchSkillTransientState>,
    persistedSettings: Flow<SettingsData>,
    key: String,
) {
    launchBlankSearchKeyChange(
        scope = scope,
        currentKey = currentTavilyApiKey,
        searchSkillState = searchSkillState,
        persistedSettings = persistedSettings,
        key = key,
        handlerTag = "settings.search.tavilyKey.change",
        devMessage = "Failed to update Tavily API key",
        keyPresent = { it.tavilyKeyPresent },
    )
}

internal fun SettingsSearchDelegate.onClearTavilyApiKey(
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

internal fun SettingsSearchDelegate.onExaApiKeyChange(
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

internal fun SettingsSearchDelegate.onExaApiKeyChange(
    scope: CoroutineScope,
    currentExaApiKey: MutableStateFlow<String>,
    searchSkillState: MutableStateFlow<SearchSkillTransientState>,
    persistedSettings: Flow<SettingsData>,
    key: String,
) {
    launchBlankSearchKeyChange(
        scope = scope,
        currentKey = currentExaApiKey,
        searchSkillState = searchSkillState,
        persistedSettings = persistedSettings,
        key = key,
        handlerTag = "settings.search.exaKey.change",
        devMessage = "Failed to update Exa API key",
        keyPresent = { it.exaKeyPresent },
    )
}

internal fun SettingsSearchDelegate.onClearExaApiKey(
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

internal fun SettingsSearchDelegate.onSearchProviderChange(
    searchSkillState: MutableStateFlow<SearchSkillTransientState>,
    provider: SearchProviderUi,
) {
    searchSkillState.update { it.copy(selectedProvider = provider) }
}

internal fun SettingsSearchDelegate.onUpdateShowSearchProviderSwitchAlert(
    scope: CoroutineScope,
    show: Boolean,
) {
    scope.launch(
        errorHandler.settingsCoroutineExceptionHandler(
            "settings.search.alerts.update",
            "Failed to update alert preference",
            "Failed to update preference",
        ),
    ) {
        preferencesUseCases.updateShowSearchProviderSwitchAlert(show)
    }
}

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal fun SettingsSearchDelegate.onSaveSearchSkillSettings(
    scope: CoroutineScope,
    persistedSettings: Flow<SettingsData>,
    transientSearchSkillState: MutableStateFlow<SearchSkillTransientState>,
    currentTavilyApiKey: MutableStateFlow<String>,
    currentExaApiKey: MutableStateFlow<String>,
    isSignedInProvider: () -> Boolean,
    onSuccess: () -> Unit,
) {
    scope.launch(
        errorHandler.settingsCoroutineExceptionHandler(
            "settings.search.skill.save",
            "Failed to save search skill settings",
            "Failed to save search settings",
        ),
    ) {
        val persisted = persistedSettings.first()
        val isSignedIn = isSignedInProvider()
        onSaveSearchSkillSettings(
            scope,
            buildSearchSkillEditorState(
                persisted,
                transientSearchSkillState.value,
                currentTavilyApiKey.value,
                currentExaApiKey.value,
            ),
            transientSearchSkillState,
            currentTavilyApiKey,
            currentExaApiKey,
            isSignedIn,
            onSuccess,
        )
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

// ENC-1060 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
private fun SettingsSearchDelegate.launchBlankSearchKeyChange(
    scope: CoroutineScope,
    currentKey: MutableStateFlow<String>,
    searchSkillState: MutableStateFlow<SearchSkillTransientState>,
    persistedSettings: Flow<SettingsData>,
    key: String,
    handlerTag: String,
    devMessage: String,
    keyPresent: (SettingsData) -> Boolean,
) {
    currentKey.value = key
    if (key.isBlank()) {
        scope.launch(
            errorHandler.settingsCoroutineExceptionHandler(
                handlerTag,
                devMessage,
                "",
            ),
        ) {
            val persisted = persistedSettings.first()
            val latestKey = currentKey.value
            if (latestKey.isBlank()) {
                applyBlankSearchKeyChange(
                    currentKey = currentKey,
                    searchSkillState = searchSkillState,
                    keyPresent = keyPresent(persisted),
                    key = latestKey,
                )
            }
        }
    }
}
