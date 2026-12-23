package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.core.ui.component.byok.withClearedProviderFilters
import com.browntowndev.enclave.core.ui.component.byok.withProviderFilterToggled
import com.browntowndev.enclave.core.ui.component.byok.withSearchQuery
import com.browntowndev.enclave.core.ui.component.byok.withSortOption
import com.browntowndev.enclave.core.ui.component.byok.mergeDiscoveredModel
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.mediaModelTypesFor
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Media configure/discovery/save coordination for onboarding, extracted from
 * [OnboardingViewModel] mirroring Settings' MediaProvidersCoordinator: scope-
 * change detection, fetch-on-scope-change with stale-result guarding, FAL
 * task enrichment with catalog merge, discovery filter callbacks, and the
 * deferred save on completion (including use-as-default assignment).
 */
internal class OnboardingMediaCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val discoverApiModelsUseCase: DiscoverApiModelsUseCase,
    private val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
    private val saveMediaProviderUseCase: SaveMediaProviderUseCase,
    private val setDefaultModelUseCase: SetDefaultModelUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    fun onMediaAssetFieldChange(asset: MediaProviderAssetUi) {
        val previous = uiState.value.mediaProviderAssetDraft
        val scopeChanged =
            previous.provider != asset.provider ||
                previous.baseUrl != asset.baseUrl ||
                previous.credentialAlias != asset.credentialAlias ||
                previous.capability != asset.capability
        val providerOrCapabilityChanged =
            previous.provider != asset.provider || previous.capability != asset.capability
        val storedAsset =
            if (providerOrCapabilityChanged) {
                asset.copy(modelName = "", tasks = emptySet())
            } else {
                asset
            }
        uiState.update { state ->
            state.copy(
                mediaProviderAssetDraft = storedAsset,
                isMediaConfigured = false,
                mediaDiscovery = if (scopeChanged) ApiModelDiscoveryUiState() else state.mediaDiscovery,
            )
        }
        if (scopeChanged) {
            launchFetchMediaModels()
        } else if (
            previous.modelName != asset.modelName &&
            asset.provider == ApiProviderUi.FAL &&
            asset.modelName.isNotBlank()
        ) {
            enrichFalMediaTasks(asset)
        }
    }

    fun onMediaCapabilitySelected(capability: MediaCapabilityUi) {
        onMediaAssetFieldChange(uiState.value.mediaProviderAssetDraft.copy(capability = capability))
    }

    fun onMediaApiKeyChanged(key: String) {
        uiState.update { it.copy(mediaApiKey = key, isMediaConfigured = false) }
    }

    fun onMediaProviderConfirmed() {
        uiState.update { it.copy(isMediaConfigured = true) }
    }

    fun onFetchMediaModels() {
        launchFetchMediaModels()
    }

    fun onUpdateMediaModelSearchQuery(query: String) {
        uiState.update {
            it.copy(mediaDiscovery = it.mediaDiscovery.withSearchQuery(query, requireChatCapability = false))
        }
    }

    fun onToggleMediaModelProviderFilter(providerName: String) {
        uiState.update {
            it.copy(
                mediaDiscovery =
                    it.mediaDiscovery.withProviderFilterToggled(providerName, requireChatCapability = false),
            )
        }
    }

    fun onClearMediaModelProviderFilters() {
        uiState.update {
            it.copy(mediaDiscovery = it.mediaDiscovery.withClearedProviderFilters(requireChatCapability = false))
        }
    }

    fun onUpdateMediaModelSortOption(sortOption: ModelSortOption) {
        uiState.update {
            it.copy(mediaDiscovery = it.mediaDiscovery.withSortOption(sortOption, requireChatCapability = false))
        }
    }

    /**
     * Persists the confirmed media draft and, when the draft asks to be used
     * as default, assigns it for each task-derived model type (falling back
     * to the capability legacy type), mirroring Settings. No-ops when media was not configured.
     */
    suspend fun saveConfiguredMediaProvider(state: OnboardingUiState) {
        if (!state.isMediaConfigured) return
        val draft = state.mediaProviderAssetDraft
        val asset =
            MediaProviderAsset(
                id = MediaProviderId(draft.id),
                displayName = draft.displayName,
                provider = draft.provider.toDomain(),
                capability = draft.capability.toDomain(),
                tasks = draft.tasks.map { it.toDomain() }.toSet(),
                modelName = draft.modelName,
                baseUrl = draft.baseUrl,
                credentialAlias =
                    draft.credentialAlias.takeIf { it.isNotBlank() }
                        ?: draft.provider.toDomain().name.lowercase(),
            )
        val mediaId =
            saveMediaProviderUseCase(asset, state.mediaApiKey.takeIf { it.isNotBlank() })
        val modelTypes = mediaModelTypesFor(asset.capability, asset.tasks)
        if (draft.useAsDefault) {
            modelTypes.forEach { modelType ->
                setDefaultModelUseCase(
                    modelType = modelType,
                    target = com.browntowndev.enclave.domain.model.config.DefaultModelTarget.Media(mediaId),
                ).failureOrNull()?.let { throw it }
            }
        }
    }

    private fun launchFetchMediaModels() {
        val state = uiState.value
        val draft = state.mediaProviderAssetDraft
        val credentialAlias = draft.credentialAlias.takeIf { it.isNotBlank() }
        if (state.mediaApiKey.isBlank() && credentialAlias == null) return
        val scopeAtLaunch = mediaDiscoveryScopeOf(draft)
        uiState.update {
            it.copy(
                mediaDiscovery = it.mediaDiscovery.copy(isLoading = true),
                mediaDiscoveryError = null,
            )
        }
        scope.launch {
            try {
                val result =
                    discoverApiModelsUseCase(
                        ApiModelDiscoveryRequest(
                            provider = draft.provider.toDomain(),
                            currentApiKey = state.mediaApiKey,
                            credentialAlias = credentialAlias,
                            baseUrl = draft.baseUrl,
                            selectedModelId = draft.modelName.takeIf { it.isNotBlank() },
                        ),
                    )
                val models =
                    ApiProviderModelPolicy
                        .filterMediaModels(
                            models = result.models,
                            capability = draft.capability.toDomain(),
                            provider = draft.provider.toDomain(),
                        ).map { it.toUi() }
                uiState.update { current ->
                    applyMediaDiscoverySuccess(current, scopeAtLaunch, models, result.isTruncated)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorHandler.handleExpected(
                    operationName = "onboarding.media.discovery",
                    userMessage = "",
                    cause = e,
                )
                uiState.update { current ->
                    applyMediaDiscoveryFailure(current, scopeAtLaunch)
                }
            }
        }
    }

    private fun enrichFalMediaTasks(asset: MediaProviderAssetUi) {
        if (!shouldEnrichFalMediaTasks(asset)) return
        scope.launch {
            try {
                val detail =
                    fetchApiProviderModelDetailUseCase(
                        provider = ApiProvider.FAL,
                        modelId = asset.modelName,
                        currentApiKey = uiState.value.mediaApiKey,
                        credentialAlias = asset.credentialAlias.takeIf { it.isNotBlank() },
                        baseUrl = asset.baseUrl,
                    ) ?: return@launch
                if (detail.tasks.isEmpty()) return@launch
                uiState.update { state ->
                    falEnrichmentUpdate(state, asset, detail)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorHandler.handleExpected(
                    operationName = "onboarding.media.detail",
                    userMessage = "",
                    cause = e,
                )
            }
        }
    }

    private fun shouldEnrichFalMediaTasks(asset: MediaProviderAssetUi): Boolean {
        if (asset.provider.toDomain() != ApiProvider.FAL) return false
        val catalogModel =
            uiState.value.mediaDiscovery.models.find { it.modelId == asset.modelName }
        if (catalogModel != null && catalogModel.tasks.isNotEmpty()) return false
        if (uiState.value.mediaApiKey.isBlank() && asset.credentialAlias.isBlank()) return false
        return true
    }

    private fun falEnrichmentUpdate(
        state: OnboardingUiState,
        asset: MediaProviderAssetUi,
        detail: com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel,
    ): OnboardingUiState {
        val current = state.mediaProviderAssetDraft
        val updatedDiscovery =
            state.mediaDiscovery.copy(
                models = mergeDiscoveredModel(state.mediaDiscovery.models, detail.toUi()),
            )
        return state.copy(
            mediaDiscovery =
                updatedDiscovery.copy(
                    filteredModels =
                        filterDiscoveredModels(
                            updatedDiscovery.models,
                            updatedDiscovery,
                            requireChatCapability = false,
                        ),
                ),
            mediaProviderAssetDraft =
                if (current.modelName == asset.modelName) {
                    current.copy(tasks = detail.tasks.map { it.toAssignmentUi() }.toSet())
                } else {
                    current
                },
        )
    }

}

private data class MediaDiscoveryScope(
    val provider: ApiProviderUi,
    val capability: MediaCapabilityUi,
    val baseUrl: String?,
    val credentialAlias: String,
)

private fun mediaDiscoveryScopeOf(draft: MediaProviderAssetUi): MediaDiscoveryScope =
    MediaDiscoveryScope(
        provider = draft.provider,
        capability = draft.capability,
        baseUrl = draft.baseUrl,
        credentialAlias = draft.credentialAlias,
    )

private fun OnboardingUiState.isMediaDiscoveryScopeCurrent(scope: MediaDiscoveryScope): Boolean {
    val draft = mediaProviderAssetDraft
    return draft.provider == scope.provider &&
        draft.capability == scope.capability &&
        draft.baseUrl == scope.baseUrl &&
        draft.credentialAlias == scope.credentialAlias
}

private fun applyMediaDiscoverySuccess(
    current: OnboardingUiState,
    scope: MediaDiscoveryScope,
    models: List<com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi>,
    isTruncated: Boolean,
): OnboardingUiState {
    if (!current.isMediaDiscoveryScopeCurrent(scope)) {
        return current
    }
    return current.copy(
        mediaDiscovery =
            current.mediaDiscovery.copy(
                models = models,
                filteredModels =
                    filterDiscoveredModels(
                        models,
                        current.mediaDiscovery,
                        requireChatCapability = false,
                    ),
                isLoading = false,
                isTruncated = isTruncated,
            ),
    )
}

private fun applyMediaDiscoveryFailure(
    current: OnboardingUiState,
    scope: MediaDiscoveryScope,
): OnboardingUiState {
    if (!current.isMediaDiscoveryScopeCurrent(scope)) {
        return current
    }
    return current.copy(
        mediaDiscovery = current.mediaDiscovery.copy(isLoading = false),
        mediaDiscoveryError = "Media model discovery failed",
    )
}
