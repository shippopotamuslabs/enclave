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

internal class SettingsSearchDelegate
    @Inject
    constructor(
        internal val preferencesUseCases: SettingsPreferencesUseCases,
        private val cloudSyncControlUseCase: CloudSyncControlUseCase,
        internal val errorHandler: ViewModelErrorHandler,
        private val enrollVaultCredentialByServerIdUseCase: EnrollVaultCredentialByServerIdUseCase,
        private val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
        private val loggingPort: LoggingPort,
    ) {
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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

        internal suspend fun deleteSearchVaultCredentialBestEffort(vaultCredentialId: String?) {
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
