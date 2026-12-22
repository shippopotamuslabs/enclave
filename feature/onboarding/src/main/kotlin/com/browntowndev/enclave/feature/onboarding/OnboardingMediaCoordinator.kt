package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.core.ui.component.byok.withClearedProviderFilters
import com.browntowndev.enclave.core.ui.component.byok.withProviderFilterToggled
import com.browntowndev.enclave.core.ui.component.byok.withSearchQuery
import com.browntowndev.enclave.core.ui.component.byok.withSortOption
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.mediaModelTypesFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Media configure/discovery/save coordination for onboarding, extracted from
 * [OnboardingViewModel] mirroring Settings' MediaProvidersCoordinator: scope-
 * change detection, fetch-on-scope-change with stale-result guarding, FAL
 * task enrichment with catalog merge, discovery filter callbacks, and the
 * deferred save on completion (including use-as-default assignment).
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
            launchFetchMediaModels(scope, uiState, discoverApiModelsUseCase, errorHandler)
        } else if (
            previous.modelName != asset.modelName &&
            asset.provider == ApiProviderUi.FAL &&
            asset.modelName.isNotBlank()
        ) {
            enrichFalMediaTasks(scope, uiState, fetchApiProviderModelDetailUseCase, errorHandler, asset)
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
        launchFetchMediaModels(scope, uiState, discoverApiModelsUseCase, errorHandler)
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
}

internal data class MediaDiscoveryScope(
    val provider: ApiProviderUi,
    val capability: MediaCapabilityUi,
    val baseUrl: String?,
    val credentialAlias: String,
)

internal fun mediaDiscoveryScopeOf(draft: MediaProviderAssetUi): MediaDiscoveryScope =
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

internal fun applyMediaDiscoverySuccess(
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

internal fun applyMediaDiscoveryFailure(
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
