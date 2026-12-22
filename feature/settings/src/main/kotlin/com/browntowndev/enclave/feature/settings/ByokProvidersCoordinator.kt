package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraft
import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toApiPresetDraft
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

private const val OPERATION_PROVIDERS_API_MODELS_FETCH = "settings.providers.api.models.fetch"

internal class ByokProvidersCoordinator
    @Inject
    constructor(
        private val apiProviderUseCases: SettingsApiProviderUseCases,
        private val deletionHelper: SettingsDeletionHelper,
        private val apiModelAssetUiMapper: ApiModelAssetUiMapper,
        private val errorHandler: ViewModelErrorHandler,
        private val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) {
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
        ) {
            if (!show) {
                apiState.update { it.copy(isOpenRouterProvidersSheetOpen = false) }
                return
            }

            if (modelId.isBlank()) {
                return
            }

            apiState.update {
                it.copy(
                    isOpenRouterProvidersSheetOpen = true,
                    isLoadingEndpoints = true,
                    endpointFetchError = false,
                )
            }

            scope.launch {
                val startedMs = clock.currentTimeMillis()
                try {
                    val endpoints =
                        apiProviderUseCases.fetchOpenRouterModelEndpoints(
                            modelId = modelId,
                            currentApiKey = currentApiKey,
                            credentialAlias = credentialAlias,
                            baseUrl = baseUrl,
                        )
                    emitEndpointsFetchOutcome(startedMs, success = true)
                    apiState.update {
                        it.copy(
                            isLoadingEndpoints = false,
                            openRouterEndpoints = endpoints,
                            endpointFetchError = false,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emitEndpointsFetchOutcome(startedMs, success = false)
                    loggingPort.error(COORDINATOR_TAG, "Failed to fetch OpenRouter model endpoints", e)
                    apiState.update {
                        it.copy(
                            isLoadingEndpoints = false,
                            endpointFetchError = true,
                        )
                    }
                    onShowSnackbar("Failed to fetch providers")
                }
            }
        }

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

            apiState.update { state ->
                val existingModels = if (discoveryScopeChanged) emptyList() else state.discoveredApiModels
                val fingerprint =
                    connectionFingerprint(
                        asset = asset,
                        apiKey = currentApiKey.value,
                        credentialAlias = resolveApiCredentialAlias(state, asset),
                    )
                state.copy(
                    assetDraft = asset,
                    selectedReusableApiCredentialAlias =
                        if (previousDraft?.provider != asset.provider) {
                            null
                        } else {
                            state.selectedReusableApiCredentialAlias
                        },
                    selectedReusableApiCredentialName =
                        if (previousDraft?.provider != asset.provider) {
                            null
                        } else {
                            state.selectedReusableApiCredentialName
                        },
                    discoveredApiModels = existingModels.mergeSelectedModel(state.presetDraft),
                    discoveredApiModelScope = if (discoveryScopeChanged) null else state.discoveredApiModelScope,
                    connectionTestStatus = state.connectionTestStatusForFingerprint(fingerprint),
                    connectionTestFingerprint =
                        if (state.connectionTestStatusForFingerprint(fingerprint) == ApiConnectionTestStatus.SUCCESS) {
                            fingerprint
                        } else {
                            null
                        },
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

        fun onSaveApiCredentials(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
            onShowSnackbar: (String) -> Unit,
        ) {
            val assetDraft = apiState.value.assetDraft ?: return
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
                val result =
                    apiProviderUseCases
                        .saveApiProviderDraft(
                            ApiProviderDraft(
                                id = ApiCredentialsId(assetDraft.credentialsId),
                                displayName = assetDraft.displayName,
                                provider = assetDraft.provider.toDomain(),
                                baseUrl = assetDraft.baseUrl,
                                credentialAlias = assetDraft.credentialAlias,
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

        /**
         * Emits the single operation outcome for one OpenRouter endpoints
         * fetch (ENC-843). This launch has no error-handler above it (the
         * failure is already surfaced as sheet state), so the outcome is
         * emitted here exactly once per attempt; emission failure
         * degrades to a local warning and never breaks the sheet flow.
         */
        private suspend fun emitEndpointsFetchOutcome(
            startedMs: Long,
            success: Boolean,
        ) {
            val nowMs = clock.currentTimeMillis()
            val outcome =
                if (success) {
                    OperationOutcome(
                        eventId = UUID.randomUUID().toString(),
                        timestampMs = nowMs,
                        operationName = OPERATION_NAME,
                        outcome = OperationOutcomeKind.SUCCESS,
                        latencyMs = (nowMs - startedMs).coerceAtLeast(0L),
                    )
                } else {
                    OperationOutcome(
                        eventId = UUID.randomUUID().toString(),
                        timestampMs = nowMs,
                        operationName = OPERATION_NAME,
                        outcome = OperationOutcomeKind.FAILURE,
                        failureClass = FailureClassification.EXPECTED,
                        errorType = OperationErrorType.UNKNOWN,
                        errorMessage = "openrouter_endpoints_failed",
                        latencyMs = (nowMs - startedMs).coerceAtLeast(0L),
                    )
                }
            suspendRunCatching {
                emitOperationOutcomeUseCase(outcome)
            }.exceptionOrNull()?.let { failure ->
                loggingPort.warning(
                    COORDINATOR_TAG,
                    "Failed to emit OpenRouter endpoints outcome: ${failure::class.simpleName}",
                )
            }
        }

        private companion object {
            const val COORDINATOR_TAG = "ByokProvidersCoordinator"
            const val OPERATION_NAME = "settings.provider.openrouter.endpoints"
        }
    }
