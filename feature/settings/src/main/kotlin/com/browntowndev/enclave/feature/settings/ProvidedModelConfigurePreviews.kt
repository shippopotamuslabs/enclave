package com.browntowndev.enclave.feature.settings

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterModelEndpointUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import java.util.Locale

private data class PreviewEndpointSpec(
    val providerName: String,
    val providerSlug: String,
    val prompt: Double,
    val completion: Double,
    val status: Int,
    val isOperational: Boolean,
)

private fun previewEndpoint(spec: PreviewEndpointSpec): OpenRouterModelEndpointUi =
    OpenRouterModelEndpointUi(
        providerName = spec.providerName,
        providerSlug = spec.providerSlug,
        contextLength = 1_000_000,
        promptPriceUsdPerMillion = spec.prompt,
        completionPriceUsdPerMillion = spec.completion,
        quantization = "fp8",
        isOperational = spec.isOperational,
        uptime1d = 99.9,
        latency30m = 420.0,
        throughput30m = 88.0,
        status = spec.status,
    )

internal val previewProvidedModelHealthyState =
    ProvidedModelConfigureUiState(
        modelId = "anthropic/claude-sonnet-4.5",
        displayName = "Anthropic: Claude Sonnet 4.5",
        priceLabel = String.format(Locale.US, "$%.2f in / $%.2f out per 1M tokens", 3.0, 15.0),
        contextLabel = "1,000,000 context",
        capabilityLabel = "Vision · Reasoning",
        isFound = true,
        allProvidersDown = false,
        endpoints =
            listOf(
                previewEndpoint(
                    PreviewEndpointSpec("Anthropic", "anthropic", 3.0, 15.0, status = 0, isOperational = true),
                ),
                previewEndpoint(
                    PreviewEndpointSpec(
                        "Amazon Bedrock EU West 1",
                        "amazon-bedrock/eu-west-1",
                        3.25,
                        16.25,
                        status = 0,
                        isOperational = true,
                    ),
                ),
                previewEndpoint(
                    PreviewEndpointSpec(
                        "Google Vertex",
                        "google-vertex/global",
                        2.85,
                        14.25,
                        status = -1,
                        isOperational = false,
                    ),
                ),
            ),
        routing = OpenRouterRoutingConfigurationUi(),
    )

internal val previewProvidedModelDownState =
    previewProvidedModelHealthyState.copy(
        modelId = "meta-llama/llama-3.3-70b-instruct-fp8",
        displayName = "Meta Llama: Llama 3.3 70B Instruct (FP8)",
        priceLabel = String.format(Locale.US, "$%.2f in / $%.2f out per 1M tokens", 0.59, 0.79),
        contextLabel = "131,072 context",
        capabilityLabel = "Vision · Reasoning",
        allProvidersDown = true,
        endpoints =
            listOf(
                previewEndpoint(
                    PreviewEndpointSpec("Together", "together", 0.59, 0.79, status = -2, isOperational = false),
                ),
            ),
        routing =
            OpenRouterRoutingConfigurationUi(
                preferredProvider = "together",
                allowFallbacks = false,
            ),
    )

@Preview(showBackground = true, name = "Provided Model Detail - Healthy (Light)")
@Preview(
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    name = "Provided Model Detail - Healthy (Dark)",
)
@Composable
private fun PreviewProvidedModelHealthy() {
    EnclaveTheme {
        ProvidedModelConfigureScreen(
            uiState = previewProvidedModelHealthyState,
            callbacks =
                ProvidedModelConfigureCallbacks(
                    onNavigateBack = {},
                    onRoutingChange = {},
                    onShowProvidersSheet = {},
                    onSelectPreferredProvider = {},
                    onDismissProvidersSheet = {},
                    onSave = {},
                ),
        )
    }
}

internal val previewProvidedModelNotFoundState =
    ProvidedModelConfigureUiState(
        modelId = "missing/model",
        isFound = false,
    )

@Preview(showBackground = true, name = "Provided Model Detail - Down (Light)")
@Preview(
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    name = "Provided Model Detail - Down (Dark)",
)
@Composable
private fun PreviewProvidedModelDown() {
    EnclaveTheme {
        ProvidedModelConfigureScreen(
            uiState = previewProvidedModelDownState,
            callbacks =
                ProvidedModelConfigureCallbacks(
                    onNavigateBack = {},
                    onRoutingChange = {},
                    onShowProvidersSheet = {},
                    onSelectPreferredProvider = {},
                    onDismissProvidersSheet = {},
                    onSave = {},
                ),
        )
    }
}

@Preview(showBackground = true, name = "Provided Model Detail - Not Found (Light)")
@Preview(
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    name = "Provided Model Detail - Not Found (Dark)",
)
@Composable
private fun PreviewProvidedModelNotFound() {
    EnclaveTheme {
        ProvidedModelConfigureScreen(
            uiState = previewProvidedModelNotFoundState,
            callbacks =
                ProvidedModelConfigureCallbacks(
                    onNavigateBack = {},
                    onRoutingChange = {},
                    onShowProvidersSheet = {},
                    onSelectPreferredProvider = {},
                    onDismissProvidersSheet = {},
                    onSave = {},
                ),
        )
    }
}
