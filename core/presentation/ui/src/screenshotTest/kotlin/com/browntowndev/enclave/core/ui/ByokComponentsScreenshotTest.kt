package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.LongSystemPromptFixture
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelPricingConfiguration
import com.browntowndev.enclave.core.ui.component.byok.CredentialsConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.CustomHeadersList
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSelectionContent
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterModelEndpointUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterProvidersSheetContent
import com.browntowndev.enclave.core.ui.component.byok.SystemPromptConfiguration
import com.browntowndev.enclave.core.ui.component.byok.SystemPromptEditSheetContent
import com.browntowndev.enclave.core.ui.component.byok.ZaiEndpointSelectionField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField

/**
 * ENC-722 goldens for the shared BYOK components moved into
 * `:core:presentation:ui`, Tonal, Light/Dark:
 * the custom-headers list, the model-selection sheet content, the
 * OpenRouter providers sheet content, the API-model pricing section, and
 * the credentials configuration form. Sheet contents are rendered directly
 * (as in the production `@Preview`s): a live modal sheet records blank in
 * the preview harness.
 */

@Composable
private fun CustomHeadersListSample() {
    val headers =
        listOf(
            CustomHeaderUi("X-Custom-Header-1", "Value 1"),
            CustomHeaderUi("X-Custom-Header-2", "Value 2"),
            CustomHeaderUi("X-Custom-Header-3", "Value 3"),
            CustomHeaderUi("X-Custom-Header-4", "Value 4"),
        )
    Column(modifier = Modifier.padding(16.dp).width(320.dp)) {
        CustomHeadersList(
            customHeaders = headers,
            onNavigateToCustomHeaders = {},
        )
    }
}

@Composable
private fun ModelSelectionSample() {
    val mockModels =
        listOf(
            DiscoveredApiModelUi(
                modelId = "openai/gpt-4o",
                name = "GPT-4o",
                contextWindowTokens = 128000,
                promptPrice = 5.0,
                completionPrice = 15.0,
                providerName = "OpenAI",
                created = 1715558400L,
            ),
            DiscoveredApiModelUi(
                modelId = "anthropic/claude-3-5-sonnet",
                name = "Claude 3.5 Sonnet",
                contextWindowTokens = 200000,
                promptPrice = 3.0,
                completionPrice = 15.0,
                providerName = "Anthropic",
                created = 1718841600L,
            ),
        )
    ModelSelectionContent(
        availableModels = mockModels,
        filteredModels = mockModels,
        searchQuery = "",
        providerFilters = setOf("OpenAI"),
        sortOption = ModelSortOption.A_TO_Z,
        onUpdateSearchQuery = {},
        onToggleProviderFilter = {},
        onClearProviderFilters = {},
        onUpdateSortOption = {},
        onModelSelected = {},
        onDismissRequest = {},
    )
}

@Composable
private fun OpenRouterProvidersSample() {
    OpenRouterProvidersSheetContent(
        openRouterEndpointsState =
            OpenRouterEndpointsUiState(
                endpoints =
                    listOf(
                        OpenRouterModelEndpointUi(
                            providerName = "Together",
                            providerSlug = "together",
                            contextLength = 131_072,
                            promptPriceUsdPerMillion = 0.7,
                            completionPriceUsdPerMillion = 0.9,
                            quantization = "fp8",
                            isOperational = true,
                            uptime1d = 99.95,
                            latency30m = 0.25,
                            throughput30m = 45.0,
                        ),
                        OpenRouterModelEndpointUi(
                            providerName = "DeepInfra",
                            providerSlug = "deepinfra",
                            contextLength = 131_072,
                            promptPriceUsdPerMillion = 1.25,
                            completionPriceUsdPerMillion = 1.25,
                            quantization = "fp16",
                            isOperational = true,
                            uptime1d = 99.99,
                            latency30m = 0.12,
                            throughput30m = 120.0,
                        ),
                        OpenRouterModelEndpointUi(
                            providerName = "Lepton",
                            providerSlug = "lepton",
                            contextLength = 65_536,
                            promptPriceUsdPerMillion = 0.5,
                            completionPriceUsdPerMillion = 0.5,
                            quantization = "",
                            isOperational = true,
                            uptime1d = 99.2,
                            latency30m = null,
                            throughput30m = null,
                        ),
                    ),
            ),
        selectedPreferredProvider = "together",
        onSelectPreferredProvider = {},
        onDismissRequest = {},
    )
}

@Composable
private fun ApiModelPricingSample() {
    Column(modifier = Modifier.padding(16.dp).width(320.dp)) {
        ApiModelPricingConfiguration(
            provider = ApiProviderUi.OPENAI,
            config =
                ApiModelConfigUi(
                    promptPriceUsdPerMillion = "5.00",
                    completionPriceUsdPerMillion = "15.00",
                    cachedPromptPriceUsdPerMillion = "1.25",
                ),
            selectedModelMetadata = null,
            onConfigChange = {},
        )
    }
}

/**
 * ENC-977 long-form probes: [LongSystemPromptFixture.TEXT] is a
 * multi-sentence system prompt with no explicit newlines, so wrapping
 * (not hard breaks) decides the rendered line count.
 */
@Composable
private fun SystemPromptEditSheetLongSample() {
    Column(modifier = Modifier.padding(16.dp).width(320.dp).height(640.dp)) {
        SystemPromptEditSheetContent(
            prompt = LongSystemPromptFixture.TEXT,
            onPromptChange = {},
            onDismiss = {},
        )
    }
}

@Composable
private fun SystemPromptConfigurationLongSample() {
    Column(modifier = Modifier.padding(16.dp).width(320.dp)) {
        SystemPromptConfiguration(
            config = ApiModelConfigUi(systemPrompt = LongSystemPromptFixture.TEXT),
            onConfigChange = {},
        )
    }
}

/**
 * Mirrors the LocalModelConfigureScreen system-prompt preview call exactly
 * (minLines/maxLines = 4, no singleLine argument) on the shared wrapper.
 */
@Composable
private fun LocalModelSystemPromptPreviewFieldSample() {
    Column(modifier = Modifier.padding(16.dp).width(320.dp)) {
        EnclaveOutlinedTextField(
            value = LongSystemPromptFixture.TEXT,
            onValueChange = {},
            label = { Text("System Prompt") },
            enabled = false,
            readOnly = true,
            minLines = 4,
            maxLines = 4,
        )
    }
}

@Composable
private fun CredentialsConfigurationFormSample() {
    Column(modifier = Modifier.padding(16.dp).width(320.dp)) {
        CredentialsConfigurationForm(
            asset =
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "My OpenAI",
                    provider = ApiProviderUi.OPENAI,
                    baseUrl = null,
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            reusableCredentials =
                listOf(
                    ReusableApiCredentialUi(
                        credentialsId = "cred-1",
                        displayName = "OpenAI Main",
                        providerLabel = "OpenAI",
                        credentialAlias = "openai-main",
                    ),
                ),
            selectedReusableCredential = null,
            apiKey = "sk-testkey1234",
            connectionTestStatus = ApiConnectionTestStatus.IDLE,
            onAssetChange = {},
            onApiKeyChange = {},
            onSelectReusableCredential = {},
            onTestConnection = {},
        )
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeadersList Tonal Light", showBackground = true)
@Composable
fun ByokCustomHeadersListTonalLightPreview() {
    ThemedSample(darkTheme = false) { CustomHeadersListSample() }
}

@PreviewTest
@Preview(name = "ByokCustomHeadersList Tonal Dark", showBackground = true)
@Composable
fun ByokCustomHeadersListTonalDarkPreview() {
    ThemedSample(darkTheme = true) { CustomHeadersListSample() }
}

@PreviewTest
@Preview(name = "ByokModelSelection Tonal Light", showBackground = true)
@Composable
fun ByokModelSelectionTonalLightPreview() {
    ThemedSample(darkTheme = false) { ModelSelectionSample() }
}

@PreviewTest
@Preview(name = "ByokModelSelection Tonal Dark", showBackground = true)
@Composable
fun ByokModelSelectionTonalDarkPreview() {
    ThemedSample(darkTheme = true) { ModelSelectionSample() }
}

@PreviewTest
@Preview(name = "ByokOpenRouterProviders Tonal Light", showBackground = true, heightDp = 1100)
@Composable
fun ByokOpenRouterProvidersTonalLightPreview() {
    ThemedSample(darkTheme = false) { OpenRouterProvidersSample() }
}

@PreviewTest
@Preview(name = "ByokOpenRouterProviders Tonal Dark", showBackground = true, heightDp = 1100)
@Composable
fun ByokOpenRouterProvidersTonalDarkPreview() {
    ThemedSample(darkTheme = true) { OpenRouterProvidersSample() }
}

@PreviewTest
@Preview(name = "ByokApiModelPricing Tonal Light", showBackground = true)
@Composable
fun ByokApiModelPricingTonalLightPreview() {
    ThemedSample(darkTheme = false) { ApiModelPricingSample() }
}

@PreviewTest
@Preview(name = "ByokApiModelPricing Tonal Dark", showBackground = true)
@Composable
fun ByokApiModelPricingTonalDarkPreview() {
    ThemedSample(darkTheme = true) { ApiModelPricingSample() }
}

@PreviewTest
@Preview(name = "ByokCredentialsForm Tonal Light", showBackground = true)
@Composable
fun ByokCredentialsFormTonalLightPreview() {
    ThemedSample(darkTheme = false) { CredentialsConfigurationFormSample() }
}

@PreviewTest
@Preview(name = "ByokCredentialsForm Tonal Dark", showBackground = true)
@Composable
fun ByokCredentialsFormTonalDarkPreview() {
    ThemedSample(darkTheme = true) { CredentialsConfigurationFormSample() }
}

@PreviewTest
@Preview(name = "ByokSystemPromptEditSheetLong Tonal Light", showBackground = true, heightDp = 700)
@Composable
fun ByokSystemPromptEditSheetLongTonalLightPreview() {
    ThemedSample(darkTheme = false) { SystemPromptEditSheetLongSample() }
}

@PreviewTest
@Preview(name = "ByokSystemPromptEditSheetLong Tonal Dark", showBackground = true, heightDp = 700)
@Composable
fun ByokSystemPromptEditSheetLongTonalDarkPreview() {
    ThemedSample(darkTheme = true) { SystemPromptEditSheetLongSample() }
}

@PreviewTest
@Preview(name = "ByokSystemPromptConfigurationLong Tonal Light", showBackground = true)
@Composable
fun ByokSystemPromptConfigurationLongTonalLightPreview() {
    ThemedSample(darkTheme = false) { SystemPromptConfigurationLongSample() }
}

@PreviewTest
@Preview(name = "ByokSystemPromptConfigurationLong Tonal Dark", showBackground = true)
@Composable
fun ByokSystemPromptConfigurationLongTonalDarkPreview() {
    ThemedSample(darkTheme = true) { SystemPromptConfigurationLongSample() }
}

@PreviewTest
@Preview(name = "ByokLocalModelSystemPromptPreviewField Tonal Light", showBackground = true)
@Composable
fun ByokLocalModelSystemPromptPreviewFieldTonalLightPreview() {
    ThemedSample(darkTheme = false) { LocalModelSystemPromptPreviewFieldSample() }
}

@PreviewTest
@Preview(name = "ByokLocalModelSystemPromptPreviewField Tonal Dark", showBackground = true)
@Composable
fun ByokLocalModelSystemPromptPreviewFieldTonalDarkPreview() {
    ThemedSample(darkTheme = true) { LocalModelSystemPromptPreviewFieldSample() }
}

// ENC-1052: the ZAI endpoint segmented control had no golden; stage it
// directly so the pill restyle is visible at this call site too.
@PreviewTest
@Preview(name = "ByokZaiEndpoint Tonal Light", showBackground = true)
@Composable
fun ByokZaiEndpointTonalLightPreview() {
    ThemedSample(darkTheme = false) { ZaiEndpointSelectionSample() }
}

@PreviewTest
@Preview(name = "ByokZaiEndpoint Tonal Dark", showBackground = true)
@Composable
fun ByokZaiEndpointTonalDarkPreview() {
    ThemedSample(darkTheme = true) { ZaiEndpointSelectionSample() }
}

@Composable
private fun ZaiEndpointSelectionSample() {
    Column(modifier = Modifier.padding(16.dp).width(320.dp)) {
        ZaiEndpointSelectionField(
            asset =
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "My ZAI",
                    provider = ApiProviderUi.ZAI,
                    baseUrl = null,
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            onAssetChange = {},
        )
    }
}

