package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.byokVaultProviderId
import com.browntowndev.enclave.domain.model.config.mediaModelTypesFor
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal class MediaProvidersCoordinator
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val apiProviderUseCases: SettingsApiProviderUseCases,
        private val mediaUseCases: SettingsMediaUseCases,
        private val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val enrollVaultCredentialByServerIdUseCase: EnrollVaultCredentialByServerIdUseCase,
        private val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
        private val loggingPort: LoggingPort,
    ) {
        private val support =
            ProviderAssetCoordinatorSupport<MediaProviderAssetUi, MediaProviderId>(
                apiProviderUseCases,
                errorHandler,
                ProviderAssetOps<MediaProviderAssetUi, MediaProviderId>(
                    newDraft = { MediaProviderAssetUi(provider = ApiProviderUi.OPENAI, capability = MediaCapabilityUi.IMAGE) },
                    selectedModelIdFor = { asset -> asset.modelName.takeIf(String::isNotBlank) },
                    filterModels = { models, _, asset ->
                        ApiProviderModelPolicy.filterMediaModels(models, asset.capability.toDomain())
                    },
                    setDefaultForId = { assignments, id, asset ->
                        mediaModelTypesFor(asset.capability.toDomain(), asset.tasks.map { it.toDomain() }.toSet())
                            .forEach { modelType ->
                                assignments
                                    .setDefaultModel(modelType, DefaultModelTarget.Media(id))
                                    .failureOrNull()
                                    ?.let { throw it }
                            }
                    },
                    clearDefault = { assignments, previous ->
                        mediaModelTypesFor(previous.capability.toDomain(), previous.tasks.map { it.toDomain() }.toSet())
                            .forEach { modelType -> assignments.clearDefaultModel(modelType) }
                    },
                    discoveryScopeChanged = { previous, asset ->
                        previous?.provider != asset.provider ||
                            previous?.baseUrl != asset.baseUrl ||
                            previous?.credentialAlias != asset.credentialAlias ||
                            previous?.capability != asset.capability
                    },
                    // Media stores the resolved alias (reusable wins over the draft's own) on the asset, even with a typed key.
                    saveCredentialAlias = { selected, draft, _ ->
                        selected?.takeIf { it.isNotBlank() } ?: draft.credentialAlias.takeIf { it.isNotBlank() }
                    },
                    // ENC-1165 vault-only media saves: a typed fal key enrolls
                    // into the vault and only the vaulted:<id> marker is
                    // stored as the credential alias (no device key). Typed
                    // keys for non-fal providers are rejected — they have no
                    // Enclave-function path. A blank-key edit keeps the
                    // existing alias untouched.
                    saveDraft = { asset, apiKey, sourceAlias ->
                        val provider = asset.provider.toDomain()
                        val typedKey = apiKey.trim()
                        val baseAsset =
                            MediaProviderAsset(
                                id = MediaProviderId(asset.id),
                                displayName = asset.displayName,
                                provider = provider,
                                capability = asset.capability.toDomain(),
                                tasks = asset.tasks.map { it.toDomain() }.toSet(),
                                modelName = asset.modelName,
                                baseUrl = asset.baseUrl,
                                credentialAlias = sourceAlias.orEmpty(),
                            )
                        when {
                            typedKey.isNotBlank() && provider == ApiProvider.FAL -> {
                                val previousVaultCredentialId =
                                    ByokVaultCredentialMarker.vaultCredentialIdFromAlias(sourceAlias.orEmpty())
                                var savedId: MediaProviderId? = null
                                enrollByServerIdAndStoreMarker(
                                    enrollByServerIdAndStoreMarkerArgs =
                                        EnrollByServerIdAndStoreMarkerArgs(
                                            enrollVaultCredentialByServerIdUseCase = enrollVaultCredentialByServerIdUseCase,
                                            deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
                                            loggingPort = loggingPort,
                                            tag = TAG,
                                            serverProviderId = ApiProvider.FAL.byokVaultProviderId.orEmpty(),
                                            label = "fal media",
                                            pendingKey = typedKey,
                                            previousVaultCredentialId = previousVaultCredentialId,
                                            isStillReferenced = ::mediaVaultCredentialStillReferenced,
                                            storeMarker = { marker ->
                                                savedId =
                                                    mediaUseCases.saveMediaProvider(
                                                        baseAsset.copy(credentialAlias = marker),
                                                        apiKey = null,
                                                    )
                                            },
                                        ),
                                )
                                savedId ?: error("Media vault save did not persist")
                            }
                            typedKey.isNotBlank() ->
                                throw IllegalStateException(
                                    "${provider.displayName} media generation is not available through Enclave functions. " +
                                        "Use a fal.ai media provider instead.",
                                )
                            else ->
                                mediaUseCases.saveMediaProvider(
                                    baseAsset,
                                    apiKey = null,
                                )
                        }
                    },
                    delete = { _, id ->
                        val vaultCredentialId =
                            mediaUseCases
                                .getMediaProviders()
                                .first()
                                .firstOrNull { it.id == id }
                                ?.let { ByokVaultCredentialMarker.vaultCredentialIdFromAlias(it.credentialAlias) }
                        mediaUseCases.deleteMediaProvider(id)
                        deleteVaultCredentialBestEffort(vaultCredentialId)
                    },
                    labels =
                        ProviderAssetLabels(
                            fetch =
                                ProviderAssetLabel(
                                    "settings.providers.media.models.fetch",
                                    "Failed to fetch media provider models",
                                    "Failed to fetch models",
                                ),
                            defaultUpdate =
                                ProviderAssetLabel(
                                    "settings.providers.media.default.update",
                                    "Failed to update default media provider",
                                    "Failed to update setting",
                                ),
                            save =
                                ProviderAssetLabel(
                                    "settings.providers.media.save",
                                    "Failed to save media provider",
                                    "Failed to save provider",
                                ),
                            delete =
                                ProviderAssetLabel(
                                    "settings.providers.media.delete",
                                    "Failed to delete media provider",
                                    "Failed to delete provider",
                                ),
                        ),
                ),
            )

        fun onShowMediaProvidersSheet(
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            show: Boolean,
        ) = support.showSheet(mediaState, show)

        fun onStartCreateMediaProviderAsset(mediaState: MutableStateFlow<MediaProvidersTransientState>) = support.startCreate(mediaState)

        fun onFetchMediaModels(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = support.fetchModels(scope, mediaState, currentApiKey)

        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        fun onMediaAssetFieldChange(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: MediaProviderAssetUi,
        ) {
            val previousModelName = (mediaState.value.assetDraft ?: mediaState.value.selectedAsset)?.modelName
            val discoveryScopeChanged = support.fieldChange(scope, mediaState, currentApiKey, assignmentsUseCases, asset)
            if (discoveryScopeChanged) {
                apiState.update { it.copy(discoveredApiModels = emptyList(), discoveredApiModelScope = null) }
            } else if (
                previousModelName != asset.modelName &&
                asset.provider == ApiProviderUi.FAL &&
                asset.modelName.isNotBlank()
            ) {
                enrichFalModelTasksIfNeeded(scope, mediaState, currentApiKey, asset)
            }
        }

        fun onSelectMediaProviderAsset(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: MediaProviderAssetUi?,
        ) {
            support.select(scope, mediaState, currentApiKey, asset)
            apiState.update { it.copy(discoveredApiModels = emptyList(), discoveredApiModelScope = null) }
        }

        fun onSaveMediaProvider(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = support.save(scope, mediaState, currentApiKey, assignmentsUseCases, onSuccess)

        fun onDeleteMediaProviderAsset(
            scope: CoroutineScope,
            id: MediaProviderId,
        ) = support.delete(scope, id)

        private fun enrichFalModelTasksIfNeeded(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            draft: MediaProviderAssetUi,
        ) {
            val catalogModel = mediaState.value.discoveredApiModels.find { it.id == draft.modelName }
            if (catalogModel?.tasks?.isNotEmpty() == true) return
            val credentialAlias = mediaState.value.resolveCredentialAlias(draft)
            if (currentApiKey.value.isBlank() && credentialAlias == null) return
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.media.modelDetails.fetch",
                    "Failed to fetch fal.ai model details",
                    "Failed to fetch model details",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val detail =
                    fetchApiProviderModelDetailUseCase(
                        provider = ApiProvider.FAL,
                        modelId = draft.modelName,
                        currentApiKey = currentApiKey.value,
                        credentialAlias = credentialAlias,
                        baseUrl = draft.baseUrl,
                    ) ?: return@launch
                if (detail.tasks.isEmpty()) return@launch
                mediaState.update { state ->
                    val updatedDraft =
                        state.assetDraft?.takeIf { it.modelName == draft.modelName }?.copy(
                            tasks = detail.tasks.map { it.toAssignmentUi() }.toSet(),
                        ) ?: state.assetDraft
                    state.copy(
                        discoveredApiModels = ApiProviderModelPolicy.mergeDiscoveredModel(state.discoveredApiModels, detail),
                        assetDraft = updatedDraft,
                    )
                }
            }
        }

        /**
         * True while another media asset or API credential row still
         * carries this vault marker (blank-key saves share markers
         * across assets); the server credential must survive for them.
         */
        private suspend fun mediaVaultCredentialStillReferenced(vaultCredentialId: String): Boolean =
            mediaUseCases
                .getMediaProviders()
                .first()
                .any { ByokVaultCredentialMarker.vaultCredentialIdFromAlias(it.credentialAlias) == vaultCredentialId } ||
                apiProviderUseCases
                    .getApiModelAssets()
                    .first()
                    .any { it.credentials.byokVaultCredentialId == vaultCredentialId }

        private suspend fun deleteVaultCredentialBestEffort(vaultCredentialId: String?) {
            deleteVaultCredentialBestEffort(
                deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
                loggingPort = loggingPort,
                tag = TAG,
                vaultCredentialId = vaultCredentialId,
                isStillReferenced = ::mediaVaultCredentialStillReferenced,
            )
        }

        private companion object {
            const val TAG = "MediaProviders"
        }
    }
