package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ByokSearchVaultProvider
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ENC-943 (TooManyFunctions, 15 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
internal class SettingsSearchDelegate
    @Inject
    constructor(
        private val preferencesUseCases: SettingsPreferencesUseCases,
        private val cloudSyncControlUseCase: CloudSyncControlUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val enrollVaultCredentialByServerIdUseCase: EnrollVaultCredentialByServerIdUseCase,
        private val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
        private val loggingPort: LoggingPort,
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
                val previousVaultId = preferencesUseCases.getSettings().first().exaVaultCredentialId
                preferencesUseCases.clearExaApiKey()
                deleteSearchVaultCredentialBestEffort(previousVaultId)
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

        // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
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
                // ENC-1165: search runs only through the Provided functions,
                // which require sign-in. A typed key enrolls into the vault
                // (the `vaulted:<id>` marker is what gets stored locally);
                // no device key is ever written.
                val searchActionPending =
                    enabled || pendingTavilyKey.isNotBlank() || pendingExaKey.isNotBlank()
                if (searchActionPending && !isSignedIn) {
                    throw IllegalStateException("Sign in to use web search.")
                }

                enrollPendingSearchKeys(pendingTavilyKey, pendingExaKey)

                preferencesUseCases.updateSearchEnabled(enabled)
                preferencesUseCases.updateSearchProvider(selectedProvider.toDomain())

                cloudSyncControlUseCase.triggerSync()

                currentTavilyApiKey.value = ""
                currentExaApiKey.value = ""
                transientSearchSkillState.value = SearchSkillTransientState()
                onSuccess()
            }
        }

        private suspend fun enrollPendingSearchKeys(
            pendingTavilyKey: String,
            pendingExaKey: String,
        ) {
            // Enroll + store markers first (F6): a failed enrollment
            // must not leave search persisted enabled with no key.
            val previousSettings = preferencesUseCases.getSettings().first()
            if (pendingTavilyKey.isNotBlank()) {
                enrollByServerIdAndStoreMarker(
                    enrollByServerIdAndStoreMarkerArgs =
                        EnrollByServerIdAndStoreMarkerArgs(
                            enrollVaultCredentialByServerIdUseCase = enrollVaultCredentialByServerIdUseCase,
                            deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
                            loggingPort = loggingPort,
                            tag = TAG,
                            serverProviderId = ByokSearchVaultProvider.TAVILY.serverId,
                            label = "Tavily search",
                            pendingKey = pendingTavilyKey,
                            previousVaultCredentialId = previousSettings.tavilyVaultCredentialId,
                            isStillReferenced = ::searchVaultCredentialStillReferenced,
                            storeMarker = { marker -> preferencesUseCases.saveTavilyApiKey(marker) },
                        ),
                )
            }
            if (pendingExaKey.isNotBlank()) {
                enrollByServerIdAndStoreMarker(
                    enrollByServerIdAndStoreMarkerArgs =
                        EnrollByServerIdAndStoreMarkerArgs(
                            enrollVaultCredentialByServerIdUseCase = enrollVaultCredentialByServerIdUseCase,
                            deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
                            loggingPort = loggingPort,
                            tag = TAG,
                            serverProviderId = ByokSearchVaultProvider.EXA.serverId,
                            label = "Exa search",
                            pendingKey = pendingExaKey,
                            previousVaultCredentialId = previousSettings.exaVaultCredentialId,
                            isStillReferenced = ::searchVaultCredentialStillReferenced,
                            storeMarker = { marker -> preferencesUseCases.saveExaApiKey(marker) },
                        ),
                )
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
                val previousVaultId = preferencesUseCases.getSettings().first().xVaultCredentialId
                preferencesUseCases.clearXApiKey()
                deleteSearchVaultCredentialBestEffort(previousVaultId)
                currentXApiKey.value = ""
            }
        }

        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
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
                if ((enabled || pendingKey.isNotBlank()) && !isSignedIn) {
                    throw IllegalStateException("Sign in to use X search.")
                }

                if (pendingKey.isNotBlank()) {
                    enrollByServerIdAndStoreMarker(
                        enrollByServerIdAndStoreMarkerArgs =
                            EnrollByServerIdAndStoreMarkerArgs(
                                enrollVaultCredentialByServerIdUseCase = enrollVaultCredentialByServerIdUseCase,
                                deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
                                loggingPort = loggingPort,
                                tag = TAG,
                                serverProviderId = ByokSearchVaultProvider.X.serverId,
                                label = "X search",
                                pendingKey = pendingKey,
                                previousVaultCredentialId = preferencesUseCases.getSettings().first().xVaultCredentialId,
                                isStillReferenced = ::searchVaultCredentialStillReferenced,
                                storeMarker = { marker -> preferencesUseCases.saveXApiKey(marker) },
                            ),
                    )
                }
                preferencesUseCases.updateXSearchEnabled(enabled)

                cloudSyncControlUseCase.triggerSync()

                currentXApiKey.value = ""
                transientXSearchState.value = XSearchTransientState()
                onSuccess()
            }
        }

        /** True while any search slot still stores this vault credential id. */
        private suspend fun searchVaultCredentialStillReferenced(vaultCredentialId: String): Boolean {
            val settings = preferencesUseCases.getSettings().first()
            return settings.tavilyVaultCredentialId == vaultCredentialId ||
                settings.exaVaultCredentialId == vaultCredentialId ||
                settings.xVaultCredentialId == vaultCredentialId
        }

        private suspend fun deleteSearchVaultCredentialBestEffort(vaultCredentialId: String?) {
            deleteVaultCredentialBestEffort(
                deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
                loggingPort = loggingPort,
                tag = TAG,
                vaultCredentialId = vaultCredentialId,
                isStillReferenced = ::searchVaultCredentialStillReferenced,
            )
        }

        private companion object {
            const val TAG = "SettingsSearch"
        }
    }
