package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.BlockedSaveReason
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.VaultBlockedReason
import com.browntowndev.enclave.application.usecase.byok.VaultRowShape
import com.browntowndev.enclave.application.usecase.byok.blockedSaveReason
import com.browntowndev.enclave.application.usecase.byok.hasCustomBaseUrl
import com.browntowndev.enclave.application.usecase.byok.salvageBlockedReason
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraft
import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toApiPresetDraft
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private data class LaunchDiscoveryFetchArgs(
    val scope: CoroutineScope,
    val apiState: MutableStateFlow<ApiProvidersTransientState>,
    val requestProvider: () -> ApiModelDiscoveryRequest,
    val operation: String,
    val userMessage: String,
    val toggleDiscovering: Boolean,
    val filterModels: (List<DiscoveredApiModel>) -> List<DiscoveredApiModel>,
)

private data class LaunchSaveApiCredentialsArgs(
    val scope: CoroutineScope,
    val apiState: MutableStateFlow<ApiProvidersTransientState>,
    val currentApiKey: MutableStateFlow<String>,
    val assetDraft: ApiModelAssetUi,
    val sharedVaultAlias: String?,
    val onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
    val onShowSnackbar: (String) -> Unit,
)

private const val OPERATION_PROVIDERS_API_MODELS_FETCH = "settings.providers.api.models.fetch"
private const val OPERATION_PROVIDERS_API_CONNECTION_TEST = "settings.providers.api.connection.test"

// ENC-943 (LargeClass, 579 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-1438 (TooManyFunctions): BYOK provider coordinator surface (asset/config CRUD, connection test, credential save/delete, vault delegation) consumed as one facade by SettingsApiProvidersDelegate; internal logic already sits in ByokVaultProvidersCoordinator and deletion/launch helpers
@Suppress("LargeClass", "TooManyFunctions")
internal class ByokProvidersCoordinator
    // ENC-1438 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val apiProviderUseCases: SettingsApiProviderUseCases,
        private val deletionHelper: SettingsDeletionHelper,
        private val apiModelAssetUiMapper: ApiModelAssetUiMapper,
        private val errorHandler: ViewModelErrorHandler,
        private val operationOutcomeEmitter: OperationOutcomeEmitter,
        private val clock: Clock,
        private val saveByokCredentialUseCase: SaveByokCredentialUseCase,
        internal val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
    ) {
        // Composition root for the two sub-coordinators below: they are
        // constructed manually here and declare no @Inject constructor.
        private val openRouterSheetCoordinator =
            OpenRouterProvidersSheetCoordinator(
                operationOutcomeEmitter = operationOutcomeEmitter,
                clock = clock,
            )

        // ENC-1168: the one vault outcome emitter, constructed here
        // and shared with the vault sub-coordinator.
        private val vaultOutcomeEmitter =
            ByokVaultOutcomeEmitter(
                operationOutcomeEmitter = operationOutcomeEmitter,
            )

        private val vaultCoordinator =
            ByokVaultProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                apiModelAssetUiMapper = apiModelAssetUiMapper,
                saveByokCredentialUseCase = saveByokCredentialUseCase,
                deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
                outcomeEmitter = vaultOutcomeEmitter,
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
        ) = openRouterSheetCoordinator.onShowOpenRouterProvidersSheet(
            scope = scope,
            apiState = apiState,
            show = show,
            modelId = modelId,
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
                        clearIfChanged(
                            providerChanged,
                            state.selectedReusableApiCredentialAlias,
                        ),
                    selectedReusableApiCredentialName =
                        clearIfChanged(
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
                        clearIfChanged(discoveryScopeChanged, state.discoveredApiModelScope),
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
                launchDiscoveryFetchArgs =
                    LaunchDiscoveryFetchArgs(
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
                        userMessage = "Failed to fetch models",
                        toggleDiscovering = true,
                        filterModels = { it.filterChatModels() },
                    ),
            )
        }

        fun onDeleteVaultedApiModelAsset(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            request: VaultDeleteRequest,
            onShowSnackbar: (String) -> Unit,
            onSuccess: () -> Unit = {},
        ) {
            // ENC-1168: the provider was resolved synchronously at
            // the entry point (sheet confirm or editor) before
            // prepareDeletion (and its execute step) can delete the
            // local row, so the vault delete failure outcome still
            // carries the provider segment.
            val provider = request.provider
            deletionHelper.prepareDeletion(
                scope = scope,
                deletionState = deletionState,
                target = ModelDeletionTarget.ApiProvider(request.credentialsId),
                errorContext =
                    DeletionErrorContext(
                        failureMessage = "Failed to delete API provider",
                        userMessage = "Failed to delete provider",
                    ),
                successCallbacks =
                    DeletionSuccessCallbacks(
                        onImmediateSuccess = onSuccess,
                        afterExecute = {
                            vaultCoordinator.deleteVaultCredential(request.vaultCredentialId, onShowSnackbar)
                        },
                    ),
            )
        }

        fun onSaveApiCredentials(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            callbacks: VaultSaveCallbacks,
            isSignedIn: Boolean = false,
        ) {
            // ENC-1165: one credential save in flight at a time. A second
            // tap while the first save runs (cold-start enroll took
            // seconds) is a no-op, so it cannot enroll twice. The flag
            // clears on every terminal path below (blocked, vault,
            // draft save) and drives the Save button's progress state.
            if (apiState.value.isSavingCredentials) return
            val assetDraft = apiState.value.assetDraft ?: return
            apiState.update { it.copy(isSavingCredentials = true) }
            val outcome =
                vaultCoordinator.onSaveVaultedCredentialsIfWanted(
                    session =
                        VaultSaveSession(
                            scope = scope,
                            apiState = apiState,
                            currentApiKey = currentApiKey,
                        ),
                    assetDraft = assetDraft,
                    isSignedIn = isSignedIn,
                    callbacks = callbacks,
                )
            val notApplicable =
                when (outcome) {
                    VaultedCredentialSaveOutcome.Handled -> return
                    is VaultedCredentialSaveOutcome.Blocked -> {
                        // ENC-1168: exactly one blocked outcome per blocked
                        // save, emitted here alongside the snackbar.
                        apiState.clearSavingCredentials()
                        enqueueBlockedSave(scope, outcome.reason, callbacks.onShowSnackbar)
                        return
                    }
                    is VaultedCredentialSaveOutcome.NotApplicable -> outcome
                }
            // Blank-key salvage (ENC-1165): a blank-key edit of an existing
            // row (credential unchanged) and sharing an already vaulted
            // credential selected as the reusable source (the new row
            // carries the same vaulted:<id> marker, no key material) are
            // the only saves that reach here; a device-key source is
            // blocked instead of stored on device.
            val sourceCredentialAlias =
                saveSourceCredentialAlias(apiState.value.selectedReusableApiCredentialAlias, currentApiKey.value)
            val sharedVaultAlias =
                sourceCredentialAlias?.takeIf {
                    com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                        .vaultCredentialIdFromAlias(it) != null
                }
            // Salvage (ENC-1168) + ENC-1496 refusal converge below.
            val blockedReason =
                blankKeyBlockedReason(isSignedIn, notApplicable, assetDraft, sourceCredentialAlias, sharedVaultAlias)
            if (blockedReason != null) {
                apiState.clearSavingCredentials()
                enqueueBlockedSave(scope, blockedReason, callbacks.onShowSnackbar)
                return
            }

            launchSaveApiCredentials(
                launchSaveApiCredentialsArgs =
                    LaunchSaveApiCredentialsArgs(
                        scope = scope,
                        apiState = apiState,
                        currentApiKey = currentApiKey,
                        assetDraft = assetDraft,
                        sharedVaultAlias = sharedVaultAlias,
                        onSuccess = callbacks.onSuccess,
                        onShowSnackbar = callbacks.onShowSnackbar,
                    ),
            )
        }

        /**
         * The blank-key blocked reason, if any (ENC-1168 device-key source;
         * ENC-1496: a blank-key edit of a vaulted row or sharing a vaulted
         * credential with a custom base URL would persist a URL the vault
         * proxy never drives, so it refuses visibly like the typed-key gate).
         */
        private fun blankKeyBlockedReason(
            isSignedIn: Boolean,
            notApplicable: VaultedCredentialSaveOutcome.NotApplicable,
            assetDraft: ApiModelAssetUi,
            sourceCredentialAlias: String?,
            sharedVaultAlias: String?,
        ): BlockedSaveReason? =
            when {
                sourceCredentialAlias != null && sharedVaultAlias == null ->
                    salvageBlockedReason(isSignedIn, notApplicable.provider, notApplicable.rowShape)
                else ->
                    vaultCustomBaseUrlBlockedReason(
                        assetDraft,
                        notApplicable.provider,
                        notApplicable.rowShape,
                        sharedVaultAlias,
                    )
            }

        private fun vaultCustomBaseUrlBlockedReason(
            assetDraft: ApiModelAssetUi,
            provider: ApiProvider,
            rowShape: VaultRowShape,
            sharedVaultAlias: String?,
        ): BlockedSaveReason? {
            val isVaultEdit = assetDraft.draftVaultValues().isVaulted || sharedVaultAlias != null
            if (!isVaultEdit || !hasCustomBaseUrl(provider, assetDraft.baseUrl)) return null
            return blockedSaveReason(
                code = VaultBlockedReason.CUSTOM_BASE_URL_UNSUPPORTED,
                provider = provider,
                rowShape = rowShape,
            )
        }

        /**
         * The one blocked-save emission pair (ENC-1168): enqueue the
         * blocked outcome on [scope], then show the snackbar copy
         * synchronously after the enqueue, for both the gate-blocked
         * and salvage-blocked sites.
         */
        private fun enqueueBlockedSave(
            scope: CoroutineScope,
            blocked: BlockedSaveReason,
            onShowSnackbar: (String) -> Unit,
        ) {
            scope.launch { vaultOutcomeEmitter.emitBlockedSave(blocked) }
            onShowSnackbar(blocked.message)
        }

        private fun launchSaveApiCredentials(launchSaveApiCredentialsArgs: LaunchSaveApiCredentialsArgs) {
            launchSaveApiCredentialsArgs.scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.providers.api.credentials.save",
                    "Failed to save API credentials",
                    "Failed to save credentials",
                ),
            ) {
                // ENC-1165: the finally clears the in-flight flag on success
                // and on failure (the exception handler shows the error and
                // onSuccess never runs, so the form stays put).
                try {
                    launchSaveApiCredentialsNow(launchSaveApiCredentialsArgs)
                } finally {
                    launchSaveApiCredentialsArgs.apiState.clearSavingCredentials()
                }
            }
        }

        private suspend fun launchSaveApiCredentialsNow(launchSaveApiCredentialsArgs: LaunchSaveApiCredentialsArgs) {
            val result =
                apiProviderUseCases
                    .saveApiProviderDraft(
                        ApiProviderDraft(
                            id = ApiCredentialsId(launchSaveApiCredentialsArgs.assetDraft.credentialsId),
                            displayName = launchSaveApiCredentialsArgs.assetDraft.displayName,
                            provider = launchSaveApiCredentialsArgs.assetDraft.provider.toDomain(),
                            baseUrl = launchSaveApiCredentialsArgs.assetDraft.baseUrl,
                            credentialAlias =
                                launchSaveApiCredentialsArgs
                                    .sharedVaultAlias ?: launchSaveApiCredentialsArgs
                                    .assetDraft
                                    .credentialAlias,
                            apiKey = "",
                            sourceCredentialAlias = null,
                        ),
                    ).getOrElse { throw it }

            val updatedAsset = apiModelAssetUiMapper.map(result.persistedAsset)
            val createdPreset = result.createdPreset?.let(apiModelAssetUiMapper::mapConfig)

            launchSaveApiCredentialsArgs.currentApiKey.value = ""
            launchSaveApiCredentialsArgs.apiState.update { state ->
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
                    vaultSaveError = null,
                )
            }
            // ENC-1165: confirmation goes out before onSuccess navigates;
            // the shared snackbar channel is buffered and the Settings
            // destination collects the same channel, so it survives.
            val linkedDisplayName = result.linkedExistingAssetDisplayName
            if (linkedDisplayName != null) {
                launchSaveApiCredentialsArgs.onShowSnackbar("Automatically linked to \"$linkedDisplayName\" API Model")
            } else {
                launchSaveApiCredentialsArgs.onShowSnackbar("Credentials saved")
            }
            launchSaveApiCredentialsArgs.onSuccess(updatedAsset, createdPreset)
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
                errorContext =
                    DeletionErrorContext(
                        failureMessage = "Failed to delete API provider",
                        userMessage = "Failed to delete provider",
                    ),
                successCallbacks =
                    DeletionSuccessCallbacks(
                        onImmediateSuccess = onSuccess,
                    ),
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
                errorContext =
                    DeletionErrorContext(
                        failureMessage = "Failed to delete API configuration",
                        userMessage = "Failed to delete configuration",
                    ),
                successCallbacks =
                    DeletionSuccessCallbacks(
                        onImmediateSuccess = onSuccess,
                    ),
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.providers.api.configuration.save",
                    "Failed to save API configuration",
                    "Failed to save configuration",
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
                errorHandler.settingsCoroutineExceptionHandler(
                    OPERATION_PROVIDERS_API_CONNECTION_TEST,
                    "Failed to test API provider connection",
                    "Connection test failed",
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
                    // ENC-1185: the Result failure path records exactly one
                    // EXPECTED outcome here; a thrown failure never reaches
                    // this call and records once via the launch handler, so
                    // paths cannot double-emit.
                    vaultOutcomeEmitter.emitConnectionTestFailure(error, OPERATION_PROVIDERS_API_CONNECTION_TEST)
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
                launchDiscoveryFetchArgs =
                    LaunchDiscoveryFetchArgs(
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
                        userMessage = "Failed to fetch model details",
                        toggleDiscovering = false,
                        filterModels = { it },
                    ),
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
                launchDiscoveryFetchArgs =
                    LaunchDiscoveryFetchArgs(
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
                        userMessage = "Failed to fetch models",
                        toggleDiscovering = true,
                        filterModels = { it },
                    ),
            )
        }

        /**
         * Shared launch/fetch/apply for the three BYOK discovery paths. The
         * paths differ only in their guards (kept at the call sites), the
         * model filter, whether [toggleDiscovering] flips the discovering
         * flag, and the error-handler label; [requestProvider] is evaluated
         * inside the launch so it reads the API key at fetch time, as before.
         */
        private fun launchDiscoveryFetch(launchDiscoveryFetchArgs: LaunchDiscoveryFetchArgs) {
            if (launchDiscoveryFetchArgs.toggleDiscovering) {
                launchDiscoveryFetchArgs.apiState.update { it.copy(isDiscoveringApiModels = true) }
            }
            launchDiscoveryFetchArgs.scope.launch {
                var provider: ApiProvider? = null
                try {
                    val request = launchDiscoveryFetchArgs.requestProvider()
                    provider = request.provider
                    val result =
                        fetchDiscoveredApiModels(
                            apiProviderUseCases = apiProviderUseCases,
                            request = request,
                        )
                    launchDiscoveryFetchArgs.apiState.update { state ->
                        state.copy(
                            discoveredApiModels = launchDiscoveryFetchArgs.filterModels(result.models),
                            discoveredApiModelScope = result.scope,
                            isDiscoveryTruncated = result.isTruncated,
                            presetDraft = state.normalizeVisionCapability(state.presetDraft, result.models),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    errorHandler.handleModelDiscoveryFailure(
                        operationName = launchDiscoveryFetchArgs.operation,
                        userMessage = launchDiscoveryFetchArgs.userMessage,
                        cause = e,
                        provider = provider,
                    )
                } finally {
                    if (launchDiscoveryFetchArgs.toggleDiscovering) {
                        launchDiscoveryFetchArgs.apiState.update { it.copy(isDiscoveringApiModels = false) }
                    }
                }
            }
        }
    }

private fun <T> clearIfChanged(
    changed: Boolean,
    currentValue: T,
): T? = if (changed) null else currentValue

private fun modelsForDiscoveryScope(
    scopeChanged: Boolean,
    currentModels: List<DiscoveredApiModel>,
    presetDraft: ApiModelConfigUi?,
): List<DiscoveredApiModel> {
    val existingModels = if (scopeChanged) emptyList() else currentModels
    return existingModels.mergeSelectedModel(presetDraft)
}

private fun fingerprintIfTestSucceeded(
    status: ApiConnectionTestStatus,
    fingerprint: String,
): String? = if (status == ApiConnectionTestStatus.SUCCESS) fingerprint else null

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
