package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.mediaModelTypesFor
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class MediaProvidersCoordinator
    @Inject
    constructor(
        apiProviderUseCases: SettingsApiProviderUseCases,
        private val mediaUseCases: SettingsMediaUseCases,
        private val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        private val support =
            ProviderAssetCoordinatorSupport<MediaProviderAssetUi, MediaProviderId>(
                apiProviderUseCases, errorHandler, ProviderAssetOps<MediaProviderAssetUi, MediaProviderId>(
                    newDraft = { MediaProviderAssetUi(provider = ApiProviderUi.OPENAI, capability = MediaCapabilityUi.IMAGE) },
                    selectedModelIdFor = { asset -> asset.modelName.takeIf(String::isNotBlank) },
                    filterModels = { models, provider, asset ->
                        ApiProviderModelPolicy.filterMediaModels(models, asset.capability.toDomain(), provider)
                    },
                    setDefaultForId = { assignments, id, asset ->
                        mediaModelTypesFor(asset.capability.toDomain(), asset.tasks.map { it.toDomain() }.toSet())
                            .forEach { modelType ->
                                assignments.setDefaultModel(modelType, null, null, mediaProviderId = id)
                                    .failureOrNull()?.let { throw it }
                            }
                    },
                    clearDefault = { assignments, previous ->
                        mediaModelTypesFor(previous.capability.toDomain(), previous.tasks.map { it.toDomain() }.toSet())
                            .forEach { modelType -> assignments.clearDefaultModel(modelType) }
                    },
                    discoveryScopeChanged = { previous, asset ->
                        previous?.provider != asset.provider || previous?.baseUrl != asset.baseUrl ||
                            previous?.credentialAlias != asset.credentialAlias || previous?.capability != asset.capability
                    },
                    // Media stores the resolved alias (reusable wins over the draft's own) on the asset, even with a typed key.
                    saveCredentialAlias = { selected, draft, _ ->
                        selected?.takeIf { it.isNotBlank() } ?: draft.credentialAlias.takeIf { it.isNotBlank() }
                    },
                    saveDraft = { asset, apiKey, sourceAlias ->
                        mediaUseCases.saveMediaProvider(
                            MediaProviderAsset(
                                id = MediaProviderId(asset.id), displayName = asset.displayName,
                                provider = asset.provider.toDomain(), capability = asset.capability.toDomain(),
                                tasks = asset.tasks.map { it.toDomain() }.toSet(), modelName = asset.modelName,
                                baseUrl = asset.baseUrl, credentialAlias = sourceAlias.orEmpty(),
                            ),
                            apiKey = apiKey.takeIf { it.isNotBlank() },
                        )
                    },
                    deleteById = { _, id -> mediaUseCases.deleteMediaProvider(id) },
                    deleteOnly = { id -> mediaUseCases.deleteMediaProvider(id) },
                    labels =
                        ProviderAssetLabels(
                            fetch = ProviderAssetLabel("settings.providers.media.models.fetch",
                                "Failed to fetch media provider models", "Failed to fetch models"),
                            defaultUpdate = ProviderAssetLabel("settings.providers.media.default.update",
                                "Failed to update default media provider", "Failed to update setting"),
                            save = ProviderAssetLabel("settings.providers.media.save",
                                "Failed to save media provider", "Failed to save provider"),
                            delete = ProviderAssetLabel("settings.providers.media.delete",
                                "Failed to delete media provider", "Failed to delete provider"),
                        ),
                ),
            )
        fun onShowMediaProvidersSheet(mediaState: MutableStateFlow<MediaProvidersTransientState>, show: Boolean) =
            support.showSheet(mediaState, show)
        fun onStartCreateMediaProviderAsset(mediaState: MutableStateFlow<MediaProvidersTransientState>) =
            support.startCreate(mediaState)
        fun onFetchMediaModels(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = support.fetchModels(scope, mediaState, currentApiKey)
        fun onMediaAssetFieldChange(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: MediaProviderAssetUi,
        ) {
            val previousDraft = mediaState.value.assetDraft ?: mediaState.value.selectedAsset
            val discoveryScopeChanged =
                previousDraft?.provider != asset.provider || previousDraft?.baseUrl != asset.baseUrl ||
                    previousDraft?.credentialAlias != asset.credentialAlias ||
                    previousDraft?.capability != asset.capability
            support.fieldChange(scope, mediaState, currentApiKey, assignmentsUseCases, asset)
            if (discoveryScopeChanged) {
                apiState.update { it.copy(discoveredApiModels = emptyList(), discoveredApiModelScope = null) }
            } else if (
                previousDraft?.modelName != asset.modelName && asset.provider == ApiProviderUi.FAL &&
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
        fun onDeleteMediaProviderAsset(scope: CoroutineScope, id: MediaProviderId) = support.delete(scope, id)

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
                    "settings.providers.media.modelDetails.fetch", "Failed to fetch fal.ai model details",
                    "Failed to fetch model details", classification = FailureClassification.EXPECTED,
                ),
            ) {
                val detail =
                    fetchApiProviderModelDetailUseCase(
                        provider = ApiProvider.FAL, modelId = draft.modelName,
                        currentApiKey = currentApiKey.value, credentialAlias = credentialAlias, baseUrl = draft.baseUrl,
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
    }
