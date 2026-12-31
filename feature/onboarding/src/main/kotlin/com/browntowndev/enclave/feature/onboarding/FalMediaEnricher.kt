package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.core.ui.component.byok.mergeDiscoveredModel
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * FAL media task enrichment for [OnboardingMediaCoordinator]: when the
 * user picks a FAL model whose catalog entry has no resolved detail yet,
 * fetches the model detail and merges its tasks into the draft and the
 * discovery catalog.
 */
internal class FalMediaEnricher(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    fun enrichFalMediaTasks(asset: MediaProviderAssetUi) {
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
                errorHandler.handleOnboardingFailure(
                    operationName = "onboarding.media.detail",
                    userMessage = "",
                    cause = e,
                    devMessage = "onboarding_media_detail_failed",
                )
            }
        }
    }

    private fun shouldEnrichFalMediaTasks(asset: MediaProviderAssetUi): Boolean {
        if (asset.provider.toDomain() != ApiProvider.FAL) return false
        val catalogModel =
            uiState.value.mediaDiscovery.models.find { it.modelId == asset.modelName }
        if (catalogModel != null && catalogModel.hasResolvedFalDetail) return false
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
