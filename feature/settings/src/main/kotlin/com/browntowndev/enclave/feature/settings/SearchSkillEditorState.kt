package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData

internal fun buildSearchSkillEditorState(
    persisted: SettingsData,
    transient: SearchSkillTransientState,
    currentTavilyApiKey: String,
    currentExaApiKey: String,
): SearchSkillEditorUiState =
    SearchSkillEditorUiState(
        isEditing = transient.isEditing,
        enabled = transient.enabled ?: persisted.searchEnabled,
        selectedProvider = transient.selectedProvider ?: persisted.searchProvider.toUi(),
        tavilyKeyPresent = persisted.tavilyKeyPresent,
        exaKeyPresent = persisted.exaKeyPresent,
        currentTavilyApiKey = currentTavilyApiKey,
        currentExaApiKey = currentExaApiKey,
        showSwitchAlert = persisted.showSearchProviderSwitchAlert,
    )
