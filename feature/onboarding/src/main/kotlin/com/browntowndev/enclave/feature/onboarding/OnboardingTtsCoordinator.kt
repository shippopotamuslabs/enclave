package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.withClearedProviderFilters
import com.browntowndev.enclave.core.ui.component.byok.withProviderFilterToggled
import com.browntowndev.enclave.core.ui.component.byok.withSearchQuery
import com.browntowndev.enclave.core.ui.component.byok.withSortOption
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * TTS provider draft, discovery, and confirmation state for
 * [OnboardingViewModel]: asset/key edits (a provider/baseUrl/credential
 * scope change resets the discovery and refetches), discovery filters,
 * and the configured flag the completion coordinator saves from.
 */
internal class OnboardingTtsCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val discoverApiModelsUseCase: DiscoverApiModelsUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    // ENC-1376 D1: open-time snapshot restored on Back, so editing in the
    // TTS pane and leaving without saving cannot destroy a confirmed
    // override (mirrors the media coordinator).
    private var configureSnapshot: TtsConfigureSnapshot? = null

    private data class TtsConfigureSnapshot(
        val draft: TtsProviderAssetUi,
        val apiKey: String,
        val isConfigured: Boolean,
    )

    fun snapshotTtsConfigure() {
        val state = uiState.value
        configureSnapshot =
            TtsConfigureSnapshot(
                draft = state.ttsProviderAssetDraft,
                apiKey = state.ttsApiKey,
                isConfigured = state.isTtsConfigured,
            )
    }

    fun restoreTtsConfigureSnapshot() {
        val snapshot = configureSnapshot ?: return
        configureSnapshot = null
        val current = uiState.value.ttsProviderAssetDraft
        val scopeChanged =
            snapshot.draft.provider != current.provider ||
                snapshot.draft.baseUrl != current.baseUrl ||
                snapshot.draft.credentialAlias != current.credentialAlias
        uiState.update { state ->
            state.copy(
                ttsProviderAssetDraft = snapshot.draft,
                ttsApiKey = snapshot.apiKey,
                isTtsConfigured = snapshot.isConfigured,
                ttsDiscovery =
                    if (scopeChanged) ApiModelDiscoveryUiState() else state.ttsDiscovery,
            )
        }
    }
    fun onTtsAssetFieldChange(asset: TtsProviderAssetUi) {
        val previous = uiState.value.ttsProviderAssetDraft
        val scopeChanged =
            previous.provider != asset.provider ||
                previous.baseUrl != asset.baseUrl ||
                previous.credentialAlias != asset.credentialAlias
        val storedAsset =
            if (previous.provider != asset.provider) {
                asset.copy(modelName = null, baseUrl = null)
            } else {
                asset
            }
        uiState.update {
            it.copy(
                ttsProviderAssetDraft = storedAsset,
                isTtsConfigured = false,
            )
        }
        if (scopeChanged) {
            uiState.update { it.copy(ttsDiscovery = ApiModelDiscoveryUiState()) }
            launchFetchTtsModels(scope, uiState, discoverApiModelsUseCase, errorHandler)
        }
    }

    fun onTtsApiKeyChanged(key: String) {
        uiState.update { it.copy(ttsApiKey = key, isTtsConfigured = false) }
    }

    fun onTtsProviderConfirmed() {
        configureSnapshot = null
        uiState.update { it.copy(isTtsConfigured = true) }
    }

    fun onFetchTtsModels() {
        launchFetchTtsModels(scope, uiState, discoverApiModelsUseCase, errorHandler)
    }

    fun onUpdateTtsModelSearchQuery(query: String) {
        uiState.update {
            it.copy(
                ttsDiscovery = it.ttsDiscovery.withSearchQuery(query, requireChatCapability = false),
            )
        }
    }

    fun onToggleTtsModelProviderFilter(providerName: String) {
        uiState.update {
            it.copy(
                ttsDiscovery =
                    it.ttsDiscovery.withProviderFilterToggled(
                        providerName,
                        requireChatCapability = false,
                    ),
            )
        }
    }

    fun onClearTtsModelProviderFilters() {
        uiState.update {
            it.copy(
                ttsDiscovery = it.ttsDiscovery.withClearedProviderFilters(requireChatCapability = false),
            )
        }
    }

    fun onUpdateTtsModelSortOption(sortOption: ModelSortOption) {
        uiState.update {
            it.copy(
                ttsDiscovery = it.ttsDiscovery.withSortOption(sortOption, requireChatCapability = false),
            )
        }
    }
}

fun OnboardingViewModel.onTtsAssetFieldChange(asset: TtsProviderAssetUi) {
    ttsCoordinator.onTtsAssetFieldChange(asset)
}

fun OnboardingViewModel.onTtsApiKeyChanged(key: String) {
    ttsCoordinator.onTtsApiKeyChanged(key)
}

fun OnboardingViewModel.onTtsProviderConfirmed() {
    ttsCoordinator.onTtsProviderConfirmed()
}

fun OnboardingViewModel.onTtsConfigureOpened() {
    ttsCoordinator.snapshotTtsConfigure()
}

fun OnboardingViewModel.onTtsConfigureBack() {
    ttsCoordinator.restoreTtsConfigureSnapshot()
}

fun OnboardingViewModel.onFetchTtsModels() {
    ttsCoordinator.onFetchTtsModels()
}

fun OnboardingViewModel.onUpdateTtsModelSearchQuery(query: String) {
    ttsCoordinator.onUpdateTtsModelSearchQuery(query)
}

fun OnboardingViewModel.onToggleTtsModelProviderFilter(providerName: String) {
    ttsCoordinator.onToggleTtsModelProviderFilter(providerName)
}

fun OnboardingViewModel.onClearTtsModelProviderFilters() {
    ttsCoordinator.onClearTtsModelProviderFilters()
}

fun OnboardingViewModel.onUpdateTtsModelSortOption(sortOption: ModelSortOption) {
    ttsCoordinator.onUpdateTtsModelSortOption(sortOption)
}
