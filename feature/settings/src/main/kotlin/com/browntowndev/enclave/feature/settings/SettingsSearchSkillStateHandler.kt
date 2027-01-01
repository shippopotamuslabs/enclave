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
 * Search-skill editor state and preference writes. The owning
 * [SettingsSearchDelegate] keeps the vault-enrolling save; this handler
 * owns transient enabled/provider edits, the switch-alert preference,
 * and the persisted-settings save entry point that feeds that save.
 */

/** Lazy signed-in check plus success callback for one persisted search-skill save (ENC-1438 grouping). */
internal data class SearchSkillPersistedSaveCallbacks(
    val isSignedInProvider: () -> Boolean,
    val onSuccess: () -> Unit,
)

internal class SettingsSearchSkillStateHandler(
    private val preferencesUseCases: SettingsPreferencesUseCases,
    private val errorHandler: ViewModelErrorHandler,
    private val saveSearchSkillSettings: (
        scope: CoroutineScope,
        searchSkillEditorState: SearchSkillEditorUiState,
        transientSearchSkillState: MutableStateFlow<SearchSkillTransientState>,
        currentTavilyApiKey: MutableStateFlow<String>,
        currentExaApiKey: MutableStateFlow<String>,
        isSignedIn: Boolean,
        onSuccess: () -> Unit,
    ) -> Unit,
) {
    fun onSearchEnabledChange(
        searchSkillState: MutableStateFlow<SearchSkillTransientState>,
        enabled: Boolean,
    ) {
        searchSkillState.update { it.copy(enabled = enabled) }
    }

    fun onSearchProviderChange(
        searchSkillState: MutableStateFlow<SearchSkillTransientState>,
        provider: SearchProviderUi,
    ) {
        searchSkillState.update { it.copy(selectedProvider = provider) }
    }

    fun onUpdateShowSearchProviderSwitchAlert(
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

    fun onSaveSearchSkillSettings(
        scope: CoroutineScope,
        persistedSettings: Flow<SettingsData>,
        transientSearchSkillState: MutableStateFlow<SearchSkillTransientState>,
        keyFlows: SearchSkillKeyFlows,
        callbacks: SearchSkillPersistedSaveCallbacks,
    ) {
        scope.launch(
            errorHandler.settingsCoroutineExceptionHandler(
                "settings.search.skill.save",
                "Failed to save search skill settings",
                "Failed to save search settings",
            ),
        ) {
            val persisted = persistedSettings.first()
            val isSignedIn = callbacks.isSignedInProvider()
            saveSearchSkillSettings(
                scope,
                buildSearchSkillEditorState(
                    persisted,
                    transientSearchSkillState.value,
                    keyFlows.currentTavilyApiKey.value,
                    keyFlows.currentExaApiKey.value,
                ),
                transientSearchSkillState,
                keyFlows.currentTavilyApiKey,
                keyFlows.currentExaApiKey,
                isSignedIn,
                callbacks.onSuccess,
            )
        }
    }
}
