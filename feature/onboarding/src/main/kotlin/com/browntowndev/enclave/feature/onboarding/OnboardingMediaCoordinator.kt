package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.withClearedProviderFilters
import com.browntowndev.enclave.core.ui.component.byok.withProviderFilterToggled
import com.browntowndev.enclave.core.ui.component.byok.withSearchQuery
import com.browntowndev.enclave.core.ui.component.byok.withSortOption
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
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
// ENC-1438 (LongParameterList): constructor takes scope/state flow plus discover-models, provider-detail, save-media-provider, and set-default-model use cases and the error handler; each is a distinct port wired at the ViewModel provision site
// ENC-1376 D1 (TooManyFunctions): the snapshot/restore pair keeps the
// configure open/confirm/back lifecycle in this coordinator; extracting it
// would scatter one configure lifecycle across a second holder.
@Suppress("LongParameterList", "TooManyFunctions")
internal class OnboardingMediaCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val discoverApiModelsUseCase: DiscoverApiModelsUseCase,
    private val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
    private val saveMediaProviderUseCase: SaveMediaProviderUseCase,
    private val setDefaultModelUseCase: SetDefaultModelUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    private val mediaDiscovery =
        MediaModelDiscovery(scope, uiState, discoverApiModelsUseCase, errorHandler)

    private val falEnricher =
        FalMediaEnricher(scope, uiState, fetchApiProviderModelDetailUseCase, errorHandler)

    // ENC-1376 D1: open-time snapshot restored on Back, so peeking at the
    // other capability row cannot destroy a confirmed override (the
    // capability switch otherwise clears model/tasks and unconfirms).
    private var configureSnapshot: MediaConfigureSnapshot? = null

    private data class MediaConfigureSnapshot(
        val draft: MediaProviderAssetUi,
        val apiKey: String,
        val isConfigured: Boolean,
    )

    private fun snapshotMediaConfigure() {
        val state = uiState.value
        configureSnapshot =
            MediaConfigureSnapshot(
                draft = state.mediaProviderAssetDraft,
                apiKey = state.mediaApiKey,
                isConfigured = state.isMediaConfigured,
            )
    }

    fun restoreMediaConfigureSnapshot() {
        val snapshot = configureSnapshot ?: return
        configureSnapshot = null
        val current = uiState.value.mediaProviderAssetDraft
        val scopeChanged =
            snapshot.draft.provider != current.provider ||
                snapshot.draft.baseUrl != current.baseUrl ||
                snapshot.draft.credentialAlias != current.credentialAlias ||
                snapshot.draft.capability != current.capability
        uiState.update { state ->
            state.copy(
                mediaProviderAssetDraft = snapshot.draft,
                mediaApiKey = snapshot.apiKey,
                isMediaConfigured = snapshot.isConfigured,
                mediaDiscovery =
                    if (scopeChanged) ApiModelDiscoveryUiState() else state.mediaDiscovery,
            )
        }
    }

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
            mediaDiscovery.launchFetchMediaModels()
        } else if (
            previous.modelName != asset.modelName &&
            asset.provider == ApiProviderUi.FAL &&
            asset.modelName.isNotBlank()
        ) {
            falEnricher.enrichFalMediaTasks(asset)
        }
    }

    fun onMediaCapabilitySelected(capability: MediaCapabilityUi) {
        // ENC-1376 D1: snapshot before the capability switch mutates.
        snapshotMediaConfigure()
        onMediaAssetFieldChange(uiState.value.mediaProviderAssetDraft.copy(capability = capability))
    }

    fun onMediaApiKeyChanged(key: String) {
        uiState.update { it.copy(mediaApiKey = key, isMediaConfigured = false) }
    }

    fun onMediaProviderConfirmed() {
        configureSnapshot = null
        uiState.update { it.copy(isMediaConfigured = true) }
    }

    fun onFetchMediaModels() {
        mediaDiscovery.launchFetchMediaModels()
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
                        ?: draft.provider
                            .toDomain()
                            .name
                            .lowercase(),
            )
        val mediaId =
            saveMediaProviderUseCase(asset, state.mediaApiKey.takeIf { it.isNotBlank() })
        val modelTypes = mediaModelTypesFor(asset.capability, asset.tasks)
        if (draft.useAsDefault) {
            modelTypes.forEach { modelType ->
                setDefaultModelUseCase(
                    modelType = modelType,
                    target =
                        com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                            .Media(mediaId),
                ).failureOrNull()?.let { throw it }
            }
        }
    }
}
