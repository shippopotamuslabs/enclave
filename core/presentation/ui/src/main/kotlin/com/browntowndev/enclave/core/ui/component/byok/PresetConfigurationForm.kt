package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField

@OptIn(ExperimentalMaterial3Api::class)
// ENC-1435 (LongParameterList): hoisted BYOK form state/callback surface shared by settings configure screens
@Suppress("LongParameterList")
@Composable
fun PresetConfigurationForm(
    provider: ApiProviderUi,
    parameterSupport: ApiModelParameterSupportUi,
    config: ApiModelConfigUi,
    selectedModelMetadata: DiscoveredApiModelUi?,
    discovery: ApiModelDiscoveryUiState,
    canFetchModels: Boolean,
    onConfigChange: (ApiModelConfigUi) -> Unit,
    onNavigateToCustomHeaders: () -> Unit,
    discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    onShowOpenRouterProvidersSheet: () -> Unit = {},
) {
    PresetDefaultsEffect(provider = provider, config = config, onConfigChange = onConfigChange)

    val hasReadonlyContextWindow = selectedModelMetadata?.contextWindowTokens != null

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EnclaveOutlinedTextField(
            value = config.displayName,
            onValueChange = { onConfigChange(config.copy(displayName = it)) },
            label = { Text("Preset Name (e.g. Creative)") },
            modifier = Modifier.padding(top = 16.dp).fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )

        PresetModelAndVisionSection(
            config = config,
            selectedModelMetadata = selectedModelMetadata,
            discovery = discovery,
            canFetchModels = canFetchModels,
            onConfigChange = onConfigChange,
            callbacks = discoveryCallbacks,
        )

        SystemPromptConfiguration(
            config = config,
            onConfigChange = onConfigChange,
        )

        IncludeReasoningContentOnRequestSwitch(
            checked = config.includeReasoningContentOnRequest,
            onCheckedChange = { enabled ->
                onConfigChange(config.copy(includeReasoningContentOnRequest = enabled))
            },
        )

        PresetOpenRouterAndPricingSection(
            provider = provider,
            config = config,
            selectedModelMetadata = selectedModelMetadata,
            onConfigChange = onConfigChange,
            onShowOpenRouterProvidersSheet = onShowOpenRouterProvidersSheet,
        )

        PresetContextTuningSection(
            parameterSupport = parameterSupport,
            config = config,
            hasReadonlyContextWindow = hasReadonlyContextWindow,
            onConfigChange = onConfigChange,
        )

        PresetHeadersSection(config = config, onNavigateToCustomHeaders = onNavigateToCustomHeaders)
    }
}

@Composable
private fun PresetDefaultsEffect(
    provider: ApiProviderUi,
    config: ApiModelConfigUi,
    onConfigChange: (ApiModelConfigUi) -> Unit,
) {
    LaunchedEffect(provider, config.id, config.isFreshPreset) {
        val normalized = config.applyProviderPresetDefaultsIfFresh(provider)
        if (normalized != config) {
            onConfigChange(normalized)
        }
    }
}

@Composable
private fun PresetOpenRouterAndPricingSection(
    provider: ApiProviderUi,
    config: ApiModelConfigUi,
    selectedModelMetadata: DiscoveredApiModelUi?,
    onConfigChange: (ApiModelConfigUi) -> Unit,
    onShowOpenRouterProvidersSheet: () -> Unit,
) {
    if (provider == ApiProviderUi.OPENROUTER) {
        OpenRouterRoutingCard(
            routing = config.openRouterRouting,
            onRoutingChange = { onConfigChange(config.copy(openRouterRouting = it)) },
            canSelectTargetProvider = config.modelId.isNotBlank(),
            onShowProvidersSheet = onShowOpenRouterProvidersSheet,
        )
    }
    ConfigurationHeader("Telemetry pricing")
    ApiModelPricingConfiguration(
        provider = provider,
        config = config,
        selectedModelMetadata = selectedModelMetadata,
        onConfigChange = onConfigChange,
    )
}

@Composable
private fun PresetContextTuningSection(
    parameterSupport: ApiModelParameterSupportUi,
    config: ApiModelConfigUi,
    hasReadonlyContextWindow: Boolean,
    onConfigChange: (ApiModelConfigUi) -> Unit,
) {
    ConfigurationHeader("Context")
    ContextConfiguration(
        config = config,
        hasReadonlyContextWindow = hasReadonlyContextWindow,
        supportsMaxTokens = parameterSupport.supportsMaxTokens,
        onConfigChange = onConfigChange,
    )
    ConfigurationHeader("Tuning")
    TuningConfiguration(
        parameterSupport = parameterSupport,
        config = config,
        onConfigChange = onConfigChange,
    )
    ParameterExclusionSection(
        parameterSupport = parameterSupport,
        config = config,
        onConfigChange = onConfigChange,
    )
}

@Composable
private fun PresetHeadersSection(
    config: ApiModelConfigUi,
    onNavigateToCustomHeaders: () -> Unit,
) {
    ConfigurationHeader("Headers")
    CustomHeadersList(
        customHeaders = config.customHeaders,
        onNavigateToCustomHeaders = onNavigateToCustomHeaders,
    )
}

@Composable
fun IncludeReasoningContentOnRequestSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    RoutingSwitchRow(
        label = "Include reasoning content on request",
        description =
            "Replay stored provider reasoning content on follow-up requests. " +
                "Enable for models that require reasoning_content after tool calls or in thinking mode.",
        checked = checked,
        onCheckedChange = onCheckedChange,
    )
}
