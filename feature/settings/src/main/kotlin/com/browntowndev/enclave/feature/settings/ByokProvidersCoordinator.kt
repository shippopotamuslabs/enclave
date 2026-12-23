package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraft
import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toApiPresetDraft
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val OPERATION_PROVIDERS_API_MODELS_FETCH = "settings.providers.api.models.fetch"

internal class ByokProvidersCoordinator
    @Inject
    constructor(
        private val apiProviderUseCases: SettingsApiProviderUseCases,
        private val deletionHelper: SettingsDeletionHelper,
        private val apiModelAssetUiMapper: ApiModelAssetUiMapper,
        private val errorHandler: ViewModelErrorHandler,
        internal val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
        private val enrollByokVaultCredentialUseCase: EnrollByokVaultCredentialUseCase,
        internal val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
    ) {
        // Composition root for the two sub-coordinators below: they are
        // constructed manually here and declare no @Inject constructor.
        private val openRouterSheetCoordinator =
            OpenRouterProvidersSheetCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                loggingPort = loggingPort,
                emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
                clock = clock,
            )

        private val vaultCoordinator =
            ByokVaultProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                apiModelAssetUiMapper = apiModelAssetUiMapper,
                loggingPort = loggingPort,
                enrollByokVaultCredentialUseCase = enrollByokVaultCredentialUseCase,
                deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
            )

        fun onShowByokSheet(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            show: Boolean,
        ) {
            apiState.update { it.copy(isSheetOpen = show) }
        }

        fun onShowOpenRouterProvidersSheet(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            show: Boolean,
            modelId: String = "",
            currentApiKey: String = "",
            credentialAlias: String? = null,
            baseUrl: String? = null,
            onShowSnackbar: (String) -> Unit = {},
        ) = openRouterSheetCoordinator.onShowOpenRouterProvidersSheet(
            scope = scope,
            apiState = apiState,
            show = show,
            modelId = modelId,
            currentApiKey = currentApiKey,
            credentialAlias = credentialAlias,
            baseUrl = baseUrl,
            onShowSnackbar = onShowSnackbar,
        )

        fun onSelectApiProviderAsset(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: ApiModelAssetUi?,
        ) {
            apiState.update {
                it.copy(
                    selectedAsset = asset,
                    assetDraft = asset,
                    presetDraft = null,
                    selectedReusableApiCredentialAlias = null,
                    selectedReusableApiCredentialName = null,
                    discoveredApiModels = emptyList<DiscoveredApiModel>().mergeSelectedModel(it.presetDraft),
                    connectionTestStatus = ApiConnectionTestStatus.IDLE,
                    connectionTestFingerprint = null,
                    storeInVault = asset?.byokVaultCredentialId != null,
                    vaultSaveError = null,
                )
            }
            currentApiKey.value = ""
            maybeFetchModelsOnReEntry(scope, apiState, currentApiKey, asset)
        }

        fun onSelectApiAsset(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            domainAsset: com.browntowndev.enclave.domain.model.config.ApiModelAsset,
        ) {
            onSelectApiProviderAsset(scope, apiState, currentApiKey, apiModelAssetUiMapper.map(domainAsset))
        }

        fun onApiKeyChanged(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            apiKey: String,
        ) {
            currentApiKey.value = apiKey
            val assetDraft = apiState.value.assetDraft ?: return
            val fingerprint =
                connectionFingerprint(
                    asset = assetDraft,
                    apiKey = apiKey,
                    credentialAlias = resolveApiCredentialAlias(apiState.value, assetDraft),
                )
            apiState.update { state ->
                val nextStatus = state.connectionTestStatusForFingerprint(fingerprint)
                state.copy(
                    connectionTestStatus = nextStatus,
                    connectionTestFingerprint =
                        if (nextStatus == ApiConnectionTestStatus.SUCCESS) fingerprint else null,
                    vaultSaveError = null,
                )
            }
        }

        fun onApiProviderAssetDraftChange(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: ApiModelAssetUi,
        ) {
            val previousDraft = apiState.value.assetDraft
            val discoveryScopeChanged = !previousDraft.matchesDiscoveryScope(asset)
            val providerChanged = previousDraft?.provider != asset.provider

            apiState.update { state ->
                val fingerprint =
                    connectionFingerprint(
                        asset = asset,
                        apiKey = currentApiKey.value,
                        credentialAlias = resolveApiCredentialAlias(state, asset),
                    )
                val nextStatus = state.connectionTestStatusForFingerprint(fingerprint)
                state.copy(
                    assetDraft = asset,
                    selectedReusableApiCredentialAlias =
                        reusableValueUnlessProviderChanged(
                            providerChanged,
                            state.selectedReusableApiCredentialAlias,
                        ),
                    selectedReusableApiCredentialName =
                        reusableValueUnlessProviderChanged(
                            providerChanged,
                            state.selectedReusableApiCredentialName,
                        ),
                    discoveredApiModels =
                        modelsForDiscoveryScope(
                            scopeChanged = discoveryScopeChanged,
                            currentModels = state.discoveredApiModels,
                            presetDraft = state.presetDraft,
                        ),
                    discoveredApiModelScope =
                        scopeUnlessChanged(discoveryScopeChanged, state.discoveredApiModelScope),
                    connectionTestStatus = nextStatus,
                    connectionTestFingerprint =
                        fingerprintIfTestSucceeded(nextStatus, fingerprint),
                )
            }
            maybeFetchSelectedXaiModelMetadata(scope, apiState, currentApiKey, asset)
        }





        fun onApiModelConfigFieldChange(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            config: ApiModelConfigUi,
        ) {
            apiState.update { state ->
                val normalized = state.normalizeVisionCapability(config.copy(isFreshPreset = false))
                state.copy(
                    presetDraft = normalized,
                    discoveredApiModels = state.discoveredApiModels.mergeSelectedModel(normalized),
                )
            }
        }

        fun onSelectApiModelConfig(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            config: ApiModelConfigUi?,
        ) {
            apiState.update {
                it.copy(
                    presetDraft = config,
                    discoveredApiModels = it.discoveredApiModels.mergeSelectedModel(config),
                )
            }
        }

        fun onFetchApiModels(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) {
            val assetDraft = apiState.value.assetDraft ?: apiState.value.selectedAsset ?: return
            val presetDraft = apiState.value.presetDraft ?: return
            val credentialAlias = resolveApiCredentialAlias(apiState.value, assetDraft)
            if (currentApiKey.value.isBlank() && credentialAlias == null) return

            launchDiscoveryFetch(
                scope = scope,
                apiState = apiState,
                requestProvider = {
                    ApiModelDiscoveryRequest(
                        provider = assetDraft.provider.toDomain(),
                        currentApiKey = currentApiKey.value,
                        credentialAlias = credentialAlias,
                        baseUrl = assetDraft.baseUrl,
                        selectedModelId = presetDraft.modelId.takeIf(String::isNotBlank),
                    )
                },
                operation = OPERATION_PROVIDERS_API_MODELS_FETCH,
                devMessage = "Failed to fetch provider models",
                userMessage = "Failed to fetch models",
                toggleDiscovering = true,
                filterModels = { it.filterChatModels() },
            )
        }

        fun onStoreInVaultChange(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            enabled: Boolean,
        ) {
            apiState.update { state ->
                // The vault proxy uses canonical provider endpoints only,
                // so enabling the vault clears any custom base URL.
                val draft = if (enabled) state.assetDraft?.copy(baseUrl = null) else state.assetDraft
                state.copy(assetDraft = draft, storeInVault = enabled, vaultSaveError = null)
            }
        }

        fun onDeleteVaultedApiModelAsset(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            id: ApiCredentialsId,
            vaultCredentialId: String,
            onShowSnackbar: (String) -> Unit,
            onSuccess: () -> Unit = {},
        ) {
            deletionHelper.prepareDeletion(
                scope = scope,
                deletionState = deletionState,
                target = ModelDeletionTarget.ApiProvider(id),
                failureMessage = "Failed to delete API provider",
                userMessage = "Failed to delete provider",
                onImmediateSuccess = onSuccess,
                afterExecute = {
                    vaultCoordinator.deleteVaultCredential(vaultCredentialId, onShowSnackbar)
                },
            )
        }

        fun onSaveApiCredentials(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
            onShowSnackbar: (String) -> Unit,
            isSignedIn: Boolean = false,
        ) {
            val assetDraft = apiState.value.assetDraft ?: return
            if (
                vaultCoordinator.onSaveVaultedCredentialsIfWanted(
                    scope = scope,
                    apiState = apiState,
                    currentApiKey = currentApiKey,
                    assetDraft = assetDraft,
                    isSignedIn = isSignedIn,
                    onSuccess = onSuccess,
                    onShowSnackbar = onShowSnackbar,
                )
            ) {
                return
            }
            val sourceCredentialAlias =
                saveSourceCredentialAlias(apiState.value.selectedReusableApiCredentialAlias, currentApiKey.value)

            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.api.credentials.save",
                    "Failed to save API credentials",
                    "Failed to save credentials",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                // Legacy save on a vaulted draft with a typed key or a
                // reusable source converts it to a device credential: the
                // server vault credential is deleted first and the row is
                // saved under a fresh alias (blank here; the repository
                // mints one), never under the vaulted: marker. A failed
                // server delete aborts the save with the row untouched.
                // A blank re-save (no key, no reusable source) falls
                // through and keeps the vaulted row as-is.
                val convertsFromVault =
                    convertsFromVault(assetDraft, currentApiKey.value, sourceCredentialAlias)
                if (!deleteVaultCredentialBeforeDeviceSave(assetDraft, convertsFromVault, onShowSnackbar)) {
                    return@launch
                }
                val result =
                    apiProviderUseCases
                        .saveApiProviderDraft(
                            ApiProviderDraft(
                                id = ApiCredentialsId(assetDraft.credentialsId),
                                displayName = assetDraft.displayName,
                                provider = assetDraft.provider.toDomain(),
                                baseUrl = assetDraft.baseUrl,
                                credentialAlias = credentialAliasForSave(convertsFromVault, assetDraft.credentialAlias),
                                apiKey = currentApiKey.value,
                                sourceCredentialAlias = sourceCredentialAlias,
                            ),
                        ).getOrElse { throw it }

                val updatedAsset = apiModelAssetUiMapper.map(result.persistedAsset)
                val createdPreset = result.createdPreset?.let(apiModelAssetUiMapper::mapConfig)

                currentApiKey.value = ""
                apiState.update { state ->
                    state.copy(
                        selectedAsset = updatedAsset,
                        assetDraft = updatedAsset,
                        presetDraft = createdPreset,
                        selectedReusableApiCredentialAlias = null,
                        selectedReusableApiCredentialName = null,
                        discoveredApiModels = state.discoveredApiModels.mergeSelectedModel(createdPreset),
                        discoveredApiModelScope = updatedAsset.toDiscoveryScope(),
                        connectionTestStatus = ApiConnectionTestStatus.IDLE,
                        connectionTestFingerprint = null,
                        storeInVault = false,
                        vaultSaveError = null,
                    )
                }
                result.linkedExistingAssetDisplayName?.let { displayName ->
                    onShowSnackbar("Automatically linked to \"$displayName\" API Model")
                }
                onSuccess(updatedAsset, createdPreset)
            }
        }

        fun onStartCreateApiModelAsset(apiState: MutableStateFlow<ApiProvidersTransientState>) {
            apiState.update {
                it.copy(
                    selectedAsset = null,
                    assetDraft =
                        ApiModelAssetUi(
                            credentialsId = "",
                            displayName = "",
                            provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENAI,
                            baseUrl = null,
                            credentialAlias = "",
                            configurations = emptyList(),
                        ),
                    discoveredApiModels = emptyList(),
                    discoveredApiModelScope = null,
                    presetDraft = null,
                    connectionTestStatus = ApiConnectionTestStatus.IDLE,
                    connectionTestFingerprint = null,
                    storeInVault = false,
                    vaultSaveError = null,
                )
            }
        }

        fun onDeleteApiModelAsset(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            id: ApiCredentialsId,
            onSuccess: () -> Unit = {},
        ) {
            deletionHelper.prepareDeletion(
                scope = scope,
                deletionState = deletionState,
                target = ModelDeletionTarget.ApiProvider(id),
                failureMessage = "Failed to delete API provider",
                userMessage = "Failed to delete provider",
                onImmediateSuccess = onSuccess,
            )
        }

        fun onDeleteApiModelConfig(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            id: ApiModelConfigurationId,
            onSuccess: () -> Unit,
        ) {
            deletionHelper.prepareDeletion(
                scope = scope,
                deletionState = deletionState,
                target = ModelDeletionTarget.ApiPreset(id),
                failureMessage = "Failed to delete API configuration",
                userMessage = "Failed to delete configuration",
                onImmediateSuccess = onSuccess,
            )
        }

        fun onSaveApiModelConfig(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            onSuccess: () -> Unit,
        ) {
            val assetDraft = apiState.value.assetDraft ?: apiState.value.selectedAsset ?: return
            val presetDraft = apiState.value.presetDraft ?: return
            val parentCredentialsId =
                ApiCredentialsId(
                    if (presetDraft.credentialsId.isNotEmpty()) {
                        presetDraft.credentialsId
                    } else {
                        assetDraft.credentialsId
                    },
                )

            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.api.configuration.save",
                    "Failed to save API configuration",
                    "Failed to save configuration",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                apiProviderUseCases
                    .saveApiPreset(
                        provider = assetDraft.provider.toDomain(),
                        parentCredentialsId = parentCredentialsId,
                        defaultReasoningEffort =
                            apiProviderUseCases.applyApiModelMetadataDefaults.defaultReasoningEffort(
                                provider = assetDraft.provider.toDomain(),
                                modelId = presetDraft.modelId,
                            ),
                        draft = presetDraft.toApiPresetDraft(),
                    ).getOrThrow()
                onSuccess()
            }
        }

        fun onTestApiProviderConnection(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            onShowSnackbar: (String) -> Unit,
        ) {
            val assetDraft = apiState.value.assetDraft ?: return
            // A saved vault credential has no device key to test with; the
            // vault proxy path is exercised by real chat calls, not here.
            if (
                assetDraft.byokVaultCredentialId != null &&
                    currentApiKey.value.isBlank() &&
                    apiState.value.selectedReusableApiCredentialAlias == null
            ) {
                return
            }
            val credentialAlias = resolveApiCredentialAlias(apiState.value, assetDraft)
            val canTest =
                currentApiKey.value.isNotBlank() ||
                    credentialAlias != null ||
                    assetDraft.credentialsId.isNotEmpty()
            if (!canTest) return

            apiState.update { it.copy(connectionTestStatus = ApiConnectionTestStatus.TESTING) }
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.api.connection.test",
                    "Failed to test API provider connection",
                    "Connection test failed",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val result =
                    apiProviderUseCases.testApiProviderConnection(
                        provider = assetDraft.provider.toDomain(),
                        currentApiKey = currentApiKey.value,
                        credentialAlias = credentialAlias,
                        baseUrl = assetDraft.baseUrl,
                    )
                val fingerprint =
                    connectionFingerprint(
                        asset = assetDraft,
                        apiKey = currentApiKey.value,
                        credentialAlias = credentialAlias,
                    )
                apiState.update { state ->
                    if (result.isSuccess) {
                        state.copy(
                            connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                            connectionTestFingerprint = fingerprint,
                        )
                    } else {
                        state.copy(
                            connectionTestStatus = ApiConnectionTestStatus.IDLE,
                            connectionTestFingerprint = null,
                        )
                    }
                }
                result.onFailure { error ->
                    onShowSnackbar(error.message ?: "Connection test failed")
                }
            }
        }

        private fun maybeFetchSelectedXaiModelMetadata(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: ApiModelAssetUi?,
        ) {
            val preset = apiState.value.presetDraft
            if (asset?.provider != com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.XAI ||
                preset == null ||
                preset.modelId.isBlank()
            ) {
                return
            }
            if (apiState.value.discoveredApiModels.isEmpty()) return
            if (apiState.value.discoveredModelFor(preset)?.contextWindowTokens != null) return

            val credentialAlias = resolveApiCredentialAlias(apiState.value, asset)
            if (currentApiKey.value.isBlank() && credentialAlias == null) return

            launchDiscoveryFetch(
                scope = scope,
                apiState = apiState,
                requestProvider = {
                    ApiModelDiscoveryRequest(
                        provider = asset.provider.toDomain(),
                        currentApiKey = currentApiKey.value,
                        credentialAlias = credentialAlias,
                        baseUrl = asset.baseUrl,
                        selectedModelId = preset.modelId,
                    )
                },
                operation = "settings.providers.api.modelDetails.fetch",
                devMessage = "Failed to fetch xAI model details",
                userMessage = "Failed to fetch model details",
                toggleDiscovering = false,
                filterModels = { it },
            )
        }

        private fun maybeFetchModelsOnReEntry(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: ApiModelAssetUi?,
        ) {
            if (asset == null) return
            val preset = apiState.value.presetDraft ?: return
            val state = apiState.value
            if (state.discoveredApiModels.isNotEmpty()) return
            if (state.isDiscoveringApiModels) return

            val credentialAlias = resolveApiCredentialAlias(state, asset)
            if (currentApiKey.value.isBlank() && credentialAlias == null) return

            launchDiscoveryFetch(
                scope = scope,
                apiState = apiState,
                requestProvider = {
                    ApiModelDiscoveryRequest(
                        provider = asset.provider.toDomain(),
                        currentApiKey = currentApiKey.value,
                        credentialAlias = credentialAlias,
                        baseUrl = asset.baseUrl,
                        selectedModelId = preset.modelId.takeIf(String::isNotBlank),
                    )
                },
                operation = OPERATION_PROVIDERS_API_MODELS_FETCH,
                devMessage = "Failed to fetch provider models on re-entry",
                userMessage = "Failed to fetch models",
                toggleDiscovering = true,
                filterModels = { it },
            )
        }

        /**
         * Shared launch/fetch/apply for the three BYOK discovery paths. The
         * paths differ only in their guards (kept at the call sites), the
         * model filter, whether [toggleDiscovering] flips the discovering
         * flag, and the error-handler label; [requestProvider] is evaluated
         * inside the launch so it reads the API key at fetch time, as before.
         */
        private fun launchDiscoveryFetch(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            requestProvider: () -> ApiModelDiscoveryRequest,
            operation: String,
            devMessage: String,
            userMessage: String,
            toggleDiscovering: Boolean,
            filterModels: (List<DiscoveredApiModel>) -> List<DiscoveredApiModel>,
        ) {
            if (toggleDiscovering) {
                apiState.update { it.copy(isDiscoveringApiModels = true) }
            }
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    operation,
                    devMessage,
                    userMessage,
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                try {
                    val result =
                        fetchDiscoveredApiModels(
                            apiProviderUseCases = apiProviderUseCases,
                            request = requestProvider(),
                        )
                    apiState.update { state ->
                        state.copy(
                            discoveredApiModels = filterModels(result.models),
                            discoveredApiModelScope = result.scope,
                            isDiscoveryTruncated = result.isTruncated,
                            presetDraft = state.normalizeVisionCapability(state.presetDraft, result.models),
                        )
                    }
                } finally {
                    if (toggleDiscovering) {
                        apiState.update { it.copy(isDiscoveringApiModels = false) }
                    }
                }
            }
        }






        /**
         * Emits the single operation outcome for one OpenRouter endpoints
         * fetch (ENC-843). This launch has no error-handler above it (the
         * failure is already surfaced as sheet state), so the outcome is
         * emitted here exactly once per attempt; emission failure
         * degrades to a local warning and never breaks the sheet flow.
         */
        companion object {
            const val COORDINATOR_TAG = "ByokProvidersCoordinator"
            const val OPERATION_NAME = "settings.provider.openrouter.endpoints"
        }
    }

private fun <T> reusableValueUnlessProviderChanged(
    providerChanged: Boolean,
    currentValue: T,
): T? = if (providerChanged) null else currentValue
private fun modelsForDiscoveryScope(
    scopeChanged: Boolean,
    currentModels: List<DiscoveredApiModel>,
    presetDraft: ApiModelConfigUi?,
): List<DiscoveredApiModel> {
    val existingModels = if (scopeChanged) emptyList() else currentModels
    return existingModels.mergeSelectedModel(presetDraft)
}

private fun <T> scopeUnlessChanged(
    scopeChanged: Boolean,
    currentScope: T,
): T? = if (scopeChanged) null else currentScope
private fun fingerprintIfTestSucceeded(
    status: ApiConnectionTestStatus,
    fingerprint: String,
): String? = if (status == ApiConnectionTestStatus.SUCCESS) fingerprint else null
private fun convertsFromVault(
    assetDraft: ApiModelAssetUi,
    currentApiKey: String,
    sourceCredentialAlias: String?,
): Boolean =
    assetDraft.byokVaultCredentialId != null &&
        (currentApiKey.isNotBlank() || sourceCredentialAlias != null)
private fun credentialAliasForSave(
    convertsFromVault: Boolean,
    draftAlias: String,
): String = if (convertsFromVault) "" else draftAlias
private suspend fun ByokProvidersCoordinator.deleteVaultCredentialBeforeDeviceSave(
    assetDraft: ApiModelAssetUi,
    convertsFromVault: Boolean,
    onShowSnackbar: (String) -> Unit,
): Boolean {
    val vaultCredentialId = assetDraft.byokVaultCredentialId
    if (!convertsFromVault || vaultCredentialId == null) return true
    return try {
        deleteByokVaultCredentialUseCase(vaultCredentialId)
        true
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        loggingPort.error(
            ByokProvidersCoordinator.COORDINATOR_TAG,
            "Failed to delete BYOK vault credential before device save",
            e,
        )
        onShowSnackbar(byokVaultErrorMessage(e, ByokVaultOperation.DELETE))
        false
    }
}

private fun connectionFingerprint(
    asset: ApiModelAssetUi,
    apiKey: String,
    credentialAlias: String?,
): String =
    apiConnectionFingerprint(
        provider = asset.provider.toDomain(),
        baseUrl = asset.baseUrl,
        apiKey = apiKey,
        credentialAlias = credentialAlias,
    )
private fun ApiProvidersTransientState.connectionTestStatusForFingerprint(fingerprint: String): ApiConnectionTestStatus =
    if (connectionTestStatus == ApiConnectionTestStatus.SUCCESS && connectionTestFingerprint != fingerprint) {
        ApiConnectionTestStatus.IDLE
    } else {
        connectionTestStatus
    }
