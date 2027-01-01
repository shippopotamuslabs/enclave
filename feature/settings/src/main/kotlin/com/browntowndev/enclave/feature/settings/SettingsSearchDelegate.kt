package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ByokSearchVaultProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Tavily/Exa key flows one search-skill save drains (ENC-1438 grouping). */
internal data class SearchSkillKeyFlows(
    val currentTavilyApiKey: MutableStateFlow<String>,
    val currentExaApiKey: MutableStateFlow<String>,
)

/** Signed-in flag plus success callback for one search-skill save (ENC-1438 grouping). */
internal data class SearchSkillSaveCallbacks(
    val isSignedIn: Boolean,
    val onSuccess: () -> Unit,
)

/** Signed-in flag plus success callback for one X-search save (ENC-1438 grouping). */
internal data class XSearchSaveCallbacks(
    val isSignedIn: Boolean,
    val onSuccess: () -> Unit,
)

/** Lazy signed-in check plus success callback for one persisted X-search save (ENC-1438 grouping). */
internal data class XSearchPersistedSaveCallbacks(
    val isSignedInProvider: () -> Boolean,
    val onSuccess: () -> Unit,
)

internal class SettingsSearchDelegate
    @Inject
    constructor(
        internal val preferencesUseCases: SettingsPreferencesUseCases,
        private val cloudSyncControlUseCase: CloudSyncControlUseCase,
        internal val errorHandler: ViewModelErrorHandler,
        private val enrollVaultCredentialByServerIdUseCase: EnrollVaultCredentialByServerIdUseCase,
        private val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
    ) {
        internal val searchSkillKeyHandler =
            SettingsSearchSkillKeyHandler(
                preferencesUseCases = preferencesUseCases,
                errorHandler = errorHandler,
                deleteSearchVaultCredentialBestEffort = ::deleteSearchVaultCredentialBestEffort,
            )

        internal val searchSkillStateHandler =
            SettingsSearchSkillStateHandler(
                preferencesUseCases = preferencesUseCases,
                errorHandler = errorHandler,
                saveSearchSkillSettings = { scope, editorState, transient, tavilyKey, exaKey, isSignedIn, onSuccess ->
                    onSaveSearchSkillSettings(
                        scope = scope,
                        searchSkillEditorState = editorState,
                        transientSearchSkillState = transient,
                        keyFlows =
                            SearchSkillKeyFlows(
                                currentTavilyApiKey = tavilyKey,
                                currentExaApiKey = exaKey,
                            ),
                        callbacks =
                            SearchSkillSaveCallbacks(
                                isSignedIn = isSignedIn,
                                onSuccess = onSuccess,
                            ),
                    )
                },
            )

        fun onSaveSearchSkillSettings(
            scope: CoroutineScope,
            searchSkillEditorState: SearchSkillEditorUiState,
            transientSearchSkillState: MutableStateFlow<SearchSkillTransientState>,
            keyFlows: SearchSkillKeyFlows,
            callbacks: SearchSkillSaveCallbacks,
        ) {
            val enabled = transientSearchSkillState.value.enabled ?: searchSkillEditorState.enabled
            val selectedProvider = transientSearchSkillState.value.selectedProvider ?: searchSkillEditorState.selectedProvider

            val pendingTavilyKey = keyFlows.currentTavilyApiKey.value.trim()
            val pendingExaKey = keyFlows.currentExaApiKey.value.trim()

            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.search.skill.save",
                    "Failed to save search skill settings",
                    "Failed to save search settings",
                ),
            ) {
                // ENC-1165: search runs only through the Provided functions,
                // which require sign-in. A typed key enrolls into the vault
                // (the `vaulted:<id>` marker is what gets stored locally);
                // no device key is ever written.
                val searchActionPending =
                    enabled || pendingTavilyKey.isNotBlank() || pendingExaKey.isNotBlank()
                if (searchActionPending && !callbacks.isSignedIn) {
                    throw IllegalStateException("Sign in to use web search.")
                }

                enrollPendingSearchKeys(pendingTavilyKey, pendingExaKey)

                preferencesUseCases.updateSearchEnabled(enabled)
                preferencesUseCases.updateSearchProvider(selectedProvider.toDomain())

                cloudSyncControlUseCase.triggerSync()

                keyFlows.currentTavilyApiKey.value = ""
                keyFlows.currentExaApiKey.value = ""
                transientSearchSkillState.value = SearchSkillTransientState()
                callbacks.onSuccess()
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.search.xKey.clear",
                    "Failed to clear X API key",
                    "Failed to clear X key",
                ),
            ) {
                val previousVaultId = preferencesUseCases.getSettings().first().xVaultCredentialId
                preferencesUseCases.clearXApiKey()
                deleteSearchVaultCredentialBestEffort(previousVaultId)
                currentXApiKey.value = ""
            }
        }

        fun onSaveXSearchSettings(
            scope: CoroutineScope,
            xSearchEditorState: XSearchEditorUiState,
            transientXSearchState: MutableStateFlow<XSearchTransientState>,
            currentXApiKey: MutableStateFlow<String>,
            callbacks: XSearchSaveCallbacks,
        ) {
            val enabled = transientXSearchState.value.enabled ?: xSearchEditorState.enabled
            val pendingKey = currentXApiKey.value.trim()

            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.search.x.save",
                    "Failed to save X search settings",
                    "Failed to save X settings",
                ),
            ) {
                if ((enabled || pendingKey.isNotBlank()) && !callbacks.isSignedIn) {
                    throw IllegalStateException("Sign in to use X search.")
                }

                if (pendingKey.isNotBlank()) {
                    enrollByServerIdAndStoreMarker(
                        enrollByServerIdAndStoreMarkerArgs =
                            EnrollByServerIdAndStoreMarkerArgs(
                                enrollVaultCredentialByServerIdUseCase = enrollVaultCredentialByServerIdUseCase,
                                deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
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
                callbacks.onSuccess()
            }
        }

        fun onSaveXSearchSettings(
            scope: CoroutineScope,
            persistedSettings: Flow<SettingsData>,
            transientXSearchState: MutableStateFlow<XSearchTransientState>,
            currentXApiKey: MutableStateFlow<String>,
            callbacks: XSearchPersistedSaveCallbacks,
        ) {
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.search.x.save",
                    "Failed to save X search settings",
                    "Failed to save X settings",
                ),
            ) {
                val persisted = persistedSettings.first()
                val isSignedIn = callbacks.isSignedInProvider()
                onSaveXSearchSettings(
                    scope = scope,
                    xSearchEditorState = buildXSearchEditorState(persisted, transientXSearchState, currentXApiKey),
                    transientXSearchState = transientXSearchState,
                    currentXApiKey = currentXApiKey,
                    callbacks =
                        XSearchSaveCallbacks(
                            isSignedIn = isSignedIn,
                            onSuccess = callbacks.onSuccess,
                        ),
                )
            }
        }

        private fun buildXSearchEditorState(
            persisted: SettingsData,
            xSearchState: MutableStateFlow<XSearchTransientState>,
            currentXApiKey: MutableStateFlow<String>,
        ): XSearchEditorUiState =
            XSearchEditorUiState(
                enabled = xSearchState.value.enabled ?: persisted.xSearchEnabled,
                apiKeyPresent = persisted.xApiKeyPresent,
                currentApiKey = currentXApiKey.value,
            )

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
                tag = TAG,
                vaultCredentialId = vaultCredentialId,
                isStillReferenced = ::searchVaultCredentialStillReferenced,
            )
        }

        private companion object {
            const val TAG = "SettingsSearch"
        }
    }
