package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.byok.withClearedProviderFilters
import com.browntowndev.enclave.core.ui.component.byok.withProviderFilterToggled
import com.browntowndev.enclave.core.ui.component.byok.withSearchQuery
import com.browntowndev.enclave.core.ui.component.byok.withSortOption
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Shared discovery stale-guard counter for [OnboardingViewModel]: bumped on
 * every discovery launch and whenever provider/key/baseUrl inputs change
 * mid-flight (see [OnboardingApiProviderCoordinator]), so stale discovery
 * completions are discarded.
 */
internal class OnboardingDiscoveryGeneration {
    var value = 0
}

/**
 * API model discovery, its filters, and the connection test for
 * [OnboardingViewModel]: launching a fetch, applying search/provider/sort
 * filters to the discovery state, testing the provider connection, and
 * the OpenRouter providers sheet flag.
 */
internal class OnboardingModelDiscoveryCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val discoveryGeneration: OnboardingDiscoveryGeneration,
    private val discoverApiModelsUseCase: DiscoverApiModelsUseCase,
    private val testApiProviderConnectionUseCase: TestApiProviderConnectionUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    fun onDiscoverModels() {
        val state = uiState.value
        if (!state.hasSelectedProvider) return
        val providerUi = state.apiModelAssetDraft.provider
        val provider = providerUi.toDomain()
        val apiKeyAtLaunch = state.apiKey
        val baseUrlAtLaunch = state.apiModelAssetDraft.baseUrl
        val generation = ++discoveryGeneration.value
        val launch =
            ApiDiscoveryLaunch(
                generation = generation,
                providerUi = providerUi,
                apiKeyAtLaunch = apiKeyAtLaunch,
                baseUrlAtLaunch = baseUrlAtLaunch,
            )
        uiState.update { it.copy(apiModelDiscovery = it.apiModelDiscovery.copy(isLoading = true), discoveryError = null) }
        scope.launch {
            try {
                val request =
                    ApiModelDiscoveryRequest(
                        provider = provider,
                        currentApiKey = state.apiKey,
                        credentialAlias = null,
                        baseUrl = state.apiModelAssetDraft.baseUrl,
                        selectedModelId = state.apiModelPresetDraft.modelId.takeIf { it.isNotBlank() },
                    )
                val result = discoverApiModelsUseCase(request)
                val models = result.models.filter { it.isChatCapable }.map { it.toUi() }
                uiState.update { current ->
                    apiDiscoverySuccessState(current, launch, discoveryGeneration.value, models, result.isTruncated)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isStaleDiscovery(
                    isStaleDiscoveryArgs = IsStaleDiscoveryArgs(
                        state = uiState.value,
                        generation = generation,
                        currentGeneration = discoveryGeneration.value,
                        providerUi = providerUi,
                        apiKeyAtLaunch = apiKeyAtLaunch,
                        baseUrlAtLaunch = baseUrlAtLaunch,
                    ),
                )) {
                    errorHandler.handleOnboardingFailure(
                        operationName = "onboarding.model.discovery",
                        userMessage = "",
                        cause = e,
                        devMessage = "onboarding_model_discovery_failed",
                    )
                    uiState.update { current ->
                        apiDiscoveryFailureState(current, launch, discoveryGeneration.value)
                    }
                }
            }
        }
    }

    fun onUpdateModelSearchQuery(query: String) {
        uiState.update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withSearchQuery(query)) }
    }

    fun onToggleModelProviderFilter(providerName: String) {
        uiState.update {
            it.copy(apiModelDiscovery = it.apiModelDiscovery.withProviderFilterToggled(providerName))
        }
    }

    fun onClearModelProviderFilters() {
        uiState.update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withClearedProviderFilters()) }
    }

    fun onUpdateModelSortOption(sortOption: ModelSortOption) {
        uiState.update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withSortOption(sortOption)) }
    }

    fun onTestApiProviderConnection() {
        val state = uiState.value
        if (!state.hasSelectedProvider) return
        val providerUi = state.apiModelAssetDraft.provider
        val provider = providerUi.toDomain()
        if (state.apiKey.isBlank()) return
        val keyAtLaunch = state.apiKey
        val baseUrlAtLaunch = state.apiModelAssetDraft.baseUrl
        uiState.update { it.copy(connectionTestStatus = ApiConnectionTestStatus.TESTING) }
        scope.launch {
            val result =
                testApiProviderConnectionUseCase(
                    provider = provider,
                    currentApiKey = state.apiKey,
                    credentialAlias = null,
                    baseUrl = state.apiModelAssetDraft.baseUrl,
                )
            uiState.update { current ->
                val stale =
                    current.apiKey != keyAtLaunch ||
                        current.apiModelAssetDraft.baseUrl != baseUrlAtLaunch ||
                        !current.hasSelectedProvider ||
                        current.apiModelAssetDraft.provider != providerUi
                current.copy(
                    connectionTestStatus =
                        if (!stale && result.isSuccess) {
                            ApiConnectionTestStatus.SUCCESS
                        } else {
                            ApiConnectionTestStatus.IDLE
                        },
                )
            }
        }
    }

    fun onShowOpenRouterProvidersSheet(show: Boolean) {
        if (!show) {
            uiState.update { it.copy(isOpenRouterProvidersSheetOpen = false) }
            return
        }
        val state = uiState.value
        val modelId = state.apiModelPresetDraft.modelId
        if (modelId.isBlank()) return
        // ENC-1168 (F7): the OpenRouter endpoints leg was deleted with
        // the direct catalog fetches; the sheet shows the empty state.
        uiState.update {
            it.copy(
                isOpenRouterProvidersSheetOpen = true,
                openRouterEndpointsState = OpenRouterEndpointsUiState(endpoints = emptyList()),
            )
        }
    }
}

fun OnboardingViewModel.onDiscoverModels() {
    modelDiscoveryCoordinator.onDiscoverModels()
}

fun OnboardingViewModel.onUpdateModelSearchQuery(query: String) {
    modelDiscoveryCoordinator.onUpdateModelSearchQuery(query)
}

fun OnboardingViewModel.onToggleModelProviderFilter(providerName: String) {
    modelDiscoveryCoordinator.onToggleModelProviderFilter(providerName)
}

fun OnboardingViewModel.onClearModelProviderFilters() {
    modelDiscoveryCoordinator.onClearModelProviderFilters()
}

fun OnboardingViewModel.onUpdateModelSortOption(sortOption: ModelSortOption) {
    modelDiscoveryCoordinator.onUpdateModelSortOption(sortOption)
}

fun OnboardingViewModel.onTestApiProviderConnection() {
    modelDiscoveryCoordinator.onTestApiProviderConnection()
}

fun OnboardingViewModel.onShowOpenRouterProvidersSheet(show: Boolean) {
    modelDiscoveryCoordinator.onShowOpenRouterProvidersSheet(show)
}
