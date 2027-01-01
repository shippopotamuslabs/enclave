package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.onboarding.ModelChoice

@Preview(name = "ModelChoiceStep — Light", showBackground = true)
@Composable
internal fun ModelChoiceStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ModelChoiceStep(
            selectedModelChoice = ModelChoice.LOCAL,
            selectedProvider = null,
            configureState =
                ConfigureStepState(
                    asset =
                        ApiModelAssetUi(
                            credentialsId = "",
                            displayName = "Anthropic",
                            provider = ApiProviderUi.ANTHROPIC,
                            baseUrl = null,
                            credentialAlias = "",
                            configurations = emptyList(),
                        ),
                    preset = ApiModelConfigUi(displayName = "", modelId = ""),
                    discovery =
                        ApiModelDiscoveryUiState(
                            models = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                            filteredModels = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                        ),
                    parameterSupport = ApiModelParameterSupportUi.DEFAULT,
                    connectionTestStatus = ApiConnectionTestStatus.IDLE,
                    apiKey = "",
                    discoveryError = null,
                    openRouterEndpointsState = OpenRouterEndpointsUiState(),
                    isOpenRouterProvidersSheetOpen = false,
                ),
            onModelChoiceSelected = {},
            onProviderSelected = {},
            configureCallbacks =
                ConfigureStepCallbacks(
                    onApiKeyChange = {},
                    onAssetChange = {},
                    onConfigChange = {},
                    onTestConnection = {},
                    discoveryCallbacks =
                        ModelDiscoveryFieldCallbacks(
                            onFetchModels = {},
                            onUpdateSearchQuery = {},
                            onToggleProviderFilter = {},
                            onClearProviderFilters = {},
                            onUpdateSortOption = {},
                        ),
                    onShowOpenRouterProvidersSheet = {},
                    onConfirm = {},
                    onBack = {},
                    onNavigateToCustomHeaders = {},
                ),
            onNext = {},
            onPrevious = {},
        )
    }
}

@Preview(name = "ModelChoiceStep — Dark", showBackground = true)
@Composable
internal fun ModelChoiceStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ModelChoiceStep(
            selectedModelChoice = ModelChoice.API,
            selectedProvider = ApiProviderUi.OPENROUTER,
            configureState =
                ConfigureStepState(
                    asset =
                        ApiModelAssetUi(
                            credentialsId = "",
                            displayName = "OpenRouter",
                            provider = ApiProviderUi.OPENROUTER,
                            baseUrl = null,
                            credentialAlias = "",
                            configurations = emptyList(),
                        ),
                    preset = ApiModelConfigUi(displayName = "Creative", modelId = "openrouter/gpt-4o"),
                    discovery =
                        ApiModelDiscoveryUiState(
                            models = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                            filteredModels = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                        ),
                    parameterSupport = ApiModelParameterSupportUi.DEFAULT,
                    connectionTestStatus = ApiConnectionTestStatus.IDLE,
                    apiKey = "sk-test",
                    discoveryError = null,
                    openRouterEndpointsState = OpenRouterEndpointsUiState(),
                    isOpenRouterProvidersSheetOpen = false,
                ),
            onModelChoiceSelected = {},
            onProviderSelected = {},
            configureCallbacks =
                ConfigureStepCallbacks(
                    onApiKeyChange = {},
                    onAssetChange = {},
                    onConfigChange = {},
                    onTestConnection = {},
                    discoveryCallbacks =
                        ModelDiscoveryFieldCallbacks(
                            onFetchModels = {},
                            onUpdateSearchQuery = {},
                            onToggleProviderFilter = {},
                            onClearProviderFilters = {},
                            onUpdateSortOption = {},
                        ),
                    onShowOpenRouterProvidersSheet = {},
                    onConfirm = {},
                    onBack = {},
                    onNavigateToCustomHeaders = {},
                ),
            onNext = {},
            onPrevious = {},
        )
    }
}
