package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(showBackground = true, name = "OpenRouter Providers Sheet")
@Composable
fun PreviewOpenRouterProvidersBottomSheet() {
    EnclaveTheme {
        OpenRouterProvidersSheetContent(
            openRouterEndpointsState = OpenRouterEndpointsUiState(endpoints = previewOpenRouterEndpoints()),
            selectedPreferredProvider = "together",
            onSelectPreferredProvider = {},
            onDismissRequest = {},
        )
    }
}

private data class PreviewEndpointSpec(
    val providerName: String,
    val providerSlug: String,
    val contextLength: Int,
    val promptPriceUsdPerMillion: Double,
    val completionPriceUsdPerMillion: Double,
    val quantization: String,
    val isOperational: Boolean,
    val uptime1d: Double?,
    val latency30m: Double?,
    val throughput30m: Double?,
)

private fun PreviewEndpointSpec.toEndpointUi(): OpenRouterModelEndpointUi =
    OpenRouterModelEndpointUi(
        providerName = providerName,
        providerSlug = providerSlug,
        contextLength = contextLength,
        promptPriceUsdPerMillion = promptPriceUsdPerMillion,
        completionPriceUsdPerMillion = completionPriceUsdPerMillion,
        quantization = quantization,
        isOperational = isOperational,
        uptime1d = uptime1d,
        latency30m = latency30m,
        throughput30m = throughput30m,
    )

private fun previewOpenRouterEndpoints(): List<OpenRouterModelEndpointUi> =
    listOf(
        PreviewEndpointSpec("Together", "together", 131_072, 0.7, 0.9, "fp8", true, 99.95, 0.25, 45.0),
        PreviewEndpointSpec("DeepInfra", "deepinfra", 131_072, 1.25, 1.25, "fp16", true, 99.99, 0.12, 120.0),
        PreviewEndpointSpec("Lepton", "lepton", 65_536, 0.5, 0.5, "", true, 99.2, null, null),
        PreviewEndpointSpec("OpenPipe", "openpipe", 8_192, 3.0, 6.0, "bf16", false, 0.0, 3.5, 5.0),
        PreviewEndpointSpec("Fireworks", "fireworks", 16_384, 0.0, 0.0, "", true, null, null, null),
    ).map { it.toEndpointUi() }
