package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Media model discovery for [OnboardingMediaCoordinator]: launches the
 * discovery fetch for the current draft and applies the result only while
 * the draft scope (provider/capability/baseUrl/credential) still matches
 * the scope captured at launch.
 */
internal class MediaModelDiscovery(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val discoverApiModelsUseCase: DiscoverApiModelsUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    fun launchFetchMediaModels() {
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
