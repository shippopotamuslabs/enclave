package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal class SettingsSearchDelegate
    @Inject
    constructor(
        private val preferencesUseCases: SettingsPreferencesUseCases,
        private val cloudSyncControlUseCase: CloudSyncControlUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun onSearchEnabledChange(
            searchSkillState: MutableStateFlow<SearchSkillTransientState>,
            enabled: Boolean,
        ) {
            searchSkillState.update { it.copy(enabled = enabled) }
        }

        fun onTavilyApiKeyChange(
            currentTavilyApiKey: MutableStateFlow<String>,
            searchSkillState: MutableStateFlow<SearchSkillTransientState>,
            tavilyKeyPresent: Boolean,
            key: String,
        ) {
            currentTavilyApiKey.value = key
            if (key.isBlank() && !tavilyKeyPresent) {
                searchSkillState.update { it.copy(enabled = false) }
            }
        }

        fun onClearTavilyApiKey(
            scope: CoroutineScope,
            currentTavilyApiKey: MutableStateFlow<String>,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.search.tavilyKey.clear",
                    "Failed to clear Tavily API key",
                    "Failed to clear search key",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.clearTavilyApiKey()
                currentTavilyApiKey.value = ""
            }
        }

        fun onExaApiKeyChange(
            currentExaApiKey: MutableStateFlow<String>,
            searchSkillState: MutableStateFlow<SearchSkillTransientState>,
            exaKeyPresent: Boolean,
            key: String,
        ) {
            currentExaApiKey.value = key
            if (key.isBlank() && !exaKeyPresent) {
                searchSkillState.update { it.copy(enabled = false) }
            }
        }

        fun onClearExaApiKey(
            scope: CoroutineScope,
            currentExaApiKey: MutableStateFlow<String>,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.search.exaKey.clear",
                    "Failed to clear Exa API key",
                    "Failed to clear search key",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.clearExaApiKey()
                currentExaApiKey.value = ""
            }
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
                errorHandler.coroutineExceptionHandler(
                    "settings.search.alerts.update",
                    "Failed to update alert preference",
                    "Failed to update preference",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateShowSearchProviderSwitchAlert(show)
            }
        }

        fun onSaveSearchSkillSettings(
            scope: CoroutineScope,
            searchSkillEditorState: SearchSkillEditorUiState,
            transientSearchSkillState: MutableStateFlow<SearchSkillTransientState>,
            currentTavilyApiKey: MutableStateFlow<String>,
            currentExaApiKey: MutableStateFlow<String>,
            isSignedIn: Boolean,
            onSuccess: () -> Unit,
        ) {
            val enabled = transientSearchSkillState.value.enabled ?: searchSkillEditorState.enabled
            val selectedProvider = transientSearchSkillState.value.selectedProvider ?: searchSkillEditorState.selectedProvider

            val pendingTavilyKey = currentTavilyApiKey.value.trim()
            val pendingExaKey = currentExaApiKey.value.trim()

            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.search.skill.save",
                    "Failed to save search skill settings",
                    "Failed to save search settings",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                if (enabled && !isSignedIn) {
                    requireSearchKeyOrThrow(selectedProvider, pendingTavilyKey, pendingExaKey, searchSkillEditorState)
                }

                preferencesUseCases.updateSearchEnabled(enabled)
                preferencesUseCases.updateSearchProvider(selectedProvider.toDomain())

                savePendingSearchKeys(pendingTavilyKey, pendingExaKey)

                cloudSyncControlUseCase.triggerSync()

                currentTavilyApiKey.value = ""
                currentExaApiKey.value = ""
                transientSearchSkillState.value = SearchSkillTransientState()
                onSuccess()
            }
        }

        private fun requireSearchKeyOrThrow(
            selectedProvider: SearchProviderUi,
            pendingTavilyKey: String,
            pendingExaKey: String,
            searchSkillEditorState: SearchSkillEditorUiState,
        ) {
            when (selectedProvider) {
                SearchProviderUi.TAVILY -> {
                    if (pendingTavilyKey.isBlank() && !searchSkillEditorState.tavilyKeyPresent) {
                        throw IllegalStateException("A Tavily API key is required to enable web search with Tavily")
                    }
                }
                SearchProviderUi.EXA -> {
                    if (pendingExaKey.isBlank() && !searchSkillEditorState.exaKeyPresent) {
                        throw IllegalStateException("An Exa API key is required to enable web search with Exa")
                    }
                }
            }
        }

        private suspend fun savePendingSearchKeys(
            pendingTavilyKey: String,
            pendingExaKey: String,
        ) {
            if (pendingTavilyKey.isNotBlank()) {
                preferencesUseCases.saveTavilyApiKey(pendingTavilyKey)
            }
            if (pendingExaKey.isNotBlank()) {
                preferencesUseCases.saveExaApiKey(pendingExaKey)
            }
        }

        fun onXSearchEnabledChange(
            xSearchState: MutableStateFlow<XSearchTransientState>,
            enabled: Boolean,
        ) {
            xSearchState.update { it.copy(enabled = enabled) }
        }

        fun onXApiKeyChange(
            currentXApiKey: MutableStateFlow<String>,
            key: String,
        ) {
            currentXApiKey.value = key
        }

        fun onClearXApiKey(
            scope: CoroutineScope,
            currentXApiKey: MutableStateFlow<String>,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.search.xKey.clear",
                    "Failed to clear X API key",
                    "Failed to clear X key",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.clearXApiKey()
                currentXApiKey.value = ""
            }
        }

        fun onSaveXSearchSettings(
            scope: CoroutineScope,
            xSearchEditorState: XSearchEditorUiState,
            transientXSearchState: MutableStateFlow<XSearchTransientState>,
            currentXApiKey: MutableStateFlow<String>,
            isSignedIn: Boolean,
            onSuccess: () -> Unit,
        ) {
            val enabled = transientXSearchState.value.enabled ?: xSearchEditorState.enabled
            val pendingKey = currentXApiKey.value.trim()

            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.search.x.save",
                    "Failed to save X search settings",
                    "Failed to save X settings",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val keyMissing = pendingKey.isBlank() && !xSearchEditorState.apiKeyPresent
                if (enabled && !isSignedIn && keyMissing) {
                    throw IllegalStateException("An X API key is required to enable X search")
                }

                preferencesUseCases.updateXSearchEnabled(enabled)
                if (pendingKey.isNotBlank()) {
                    preferencesUseCases.saveXApiKey(pendingKey)
                }

                cloudSyncControlUseCase.triggerSync()

                currentXApiKey.value = ""
                transientXSearchState.value = XSearchTransientState()
                onSuccess()
            }
        }
    }
