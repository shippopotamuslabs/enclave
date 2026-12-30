package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.core.ui.component.byok.mergeDiscoveredModel
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun launchFetchMediaModels(
    scope: CoroutineScope,
    uiState: MutableStateFlow<OnboardingUiState>,
    discoverApiModelsUseCase: DiscoverApiModelsUseCase,
    errorHandler: ViewModelErrorHandler,
) {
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
                    ).map { it.toUi() }
            uiState.update { current ->
                applyMediaDiscoverySuccess(current, scopeAtLaunch, models, result.isTruncated)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleOnboardingFailure(
                operationName = "onboarding.media.discovery",
                userMessage = "",
                cause = e,
                devMessage = "onboarding_media_discovery_failed",
            )
            uiState.update { current ->
                applyMediaDiscoveryFailure(current, scopeAtLaunch)
            }
        }
    }
}

internal fun enrichFalMediaTasks(
    scope: CoroutineScope,
    uiState: MutableStateFlow<OnboardingUiState>,
    fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
    errorHandler: ViewModelErrorHandler,
    asset: MediaProviderAssetUi,
) {
    if (!shouldEnrichFalMediaTasks(uiState, asset)) return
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
            errorHandler.handleOnboardingFailure(
                operationName = "onboarding.media.detail",
                userMessage = "",
                cause = e,
                devMessage = "onboarding_media_detail_failed",
            )
        }
    }
}

internal fun shouldEnrichFalMediaTasks(
    uiState: MutableStateFlow<OnboardingUiState>,
    asset: MediaProviderAssetUi,
): Boolean {
    if (asset.provider.toDomain() != ApiProvider.FAL) return false
    val catalogModel =
        uiState.value.mediaDiscovery.models.find { it.modelId == asset.modelName }
    if (catalogModel != null && catalogModel.hasInputSchema && catalogModel.tasks.isNotEmpty()) return false
    if (uiState.value.mediaApiKey.isBlank() && asset.credentialAlias.isBlank()) return false
    return true
}

internal fun falEnrichmentUpdate(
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
