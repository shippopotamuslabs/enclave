@file:Suppress("LongParameterList", "MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.ModelChoice

@Composable
internal fun ApiProviderRowLabel(
    label: String,
    isSelected: Boolean,
) {
    Text(
        text = label,
        style =
            EnclaveThemeAccessor.spec.typography.bodyLarge.copy(
                fontWeight = apiProviderLabelWeight(isSelected),
            ),
        color = apiProviderLabelColor(isSelected),
    )
}

private fun apiProviderLabelWeight(isSelected: Boolean): FontWeight =
    if (isSelected) FontWeight.Bold else FontWeight.Medium

@Composable
private fun apiProviderLabelColor(
    isSelected: Boolean,
): androidx.compose.ui.graphics.Color =
    if (isSelected) EnclaveThemeAccessor.colors.accent else EnclaveThemeAccessor.colors.textPrimary

private fun apiProviderConfigureText(isConfigured: Boolean): String =
    if (isConfigured) "Configured" else "Configure"

@Composable
internal fun ApiProviderConfigureAction(
    provider: ApiProviderUi,
    isConfigured: Boolean,
    onConfigureSelected: () -> Unit,
) {
    Text(
        text = apiProviderConfigureText(isConfigured),
        modifier =
            Modifier
                .clickable { onConfigureSelected() }
                .semantics { contentDescription = "Configure ${provider.displayName}" }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        style = EnclaveThemeAccessor.spec.typography.labelSmall,
        color = EnclaveThemeAccessor.colors.accent,
    )
}

@Composable
internal fun ModelChoiceStepBottomBar(
    canContinue: Boolean,
    onPrevious: () -> Unit,
    onContinueClick: () -> Unit,
) {
    // Bottom Navigation Bar
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveSecondaryButton(
            text = "BACK",
            onClick = onPrevious,
            modifier = Modifier.weight(1f),
        )
        EnclavePrimaryButton(
            text = "CONTINUE",
            onClick = onContinueClick,
            enabled = canContinue,
            modifier = Modifier.weight(1.5f),
        )
    }
}

@Preview(name = "ModelChoiceStep — Light", showBackground = true)
@Composable
internal fun ModelChoiceStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ModelChoiceStep(
            selectedModelChoice = ModelChoice.LOCAL,
            selectedProvider = null,
            apiModelAssetDraft =
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "Anthropic",
                    provider = ApiProviderUi.ANTHROPIC,
                    baseUrl = null,
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            apiModelPresetDraft =
                ApiModelConfigUi(displayName = "", modelId = ""),
            apiModelDiscovery =
                ApiModelDiscoveryUiState(
                    models = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                    filteredModels = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                ),
            apiModelParameterSupport = ApiModelParameterSupportUi.DEFAULT,
            connectionTestStatus = ApiConnectionTestStatus.IDLE,
            apiKey = "",
            discoveryError = null,
            openRouterEndpointsState = OpenRouterEndpointsUiState(),
            isOpenRouterProvidersSheetOpen = false,
            onModelChoiceSelected = {},
            onProviderSelected = {},
            onApiKeyChanged = {},
            onApiModelAssetFieldChange = {},
            onApiModelConfigFieldChange = {},
            onTestApiProviderConnection = {},
            discoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = {},
                    onUpdateSearchQuery = {},
                    onToggleProviderFilter = {},
                    onClearProviderFilters = {},
                    onUpdateSortOption = {},
                ),
            onShowOpenRouterProvidersSheet = {},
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
            apiModelAssetDraft =
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "OpenRouter",
                    provider = ApiProviderUi.OPENROUTER,
                    baseUrl = null,
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            apiModelPresetDraft =
                ApiModelConfigUi(displayName = "Creative", modelId = "openrouter/gpt-4o"),
            apiModelDiscovery =
                ApiModelDiscoveryUiState(
                    models = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                    filteredModels = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                ),
            apiModelParameterSupport = ApiModelParameterSupportUi.DEFAULT,
            connectionTestStatus = ApiConnectionTestStatus.IDLE,
            apiKey = "sk-test",
            discoveryError = null,
            openRouterEndpointsState = OpenRouterEndpointsUiState(),
            isOpenRouterProvidersSheetOpen = false,
            onModelChoiceSelected = {},
            onProviderSelected = {},
            onApiKeyChanged = {},
            onApiModelAssetFieldChange = {},
            onApiModelConfigFieldChange = {},
            onTestApiProviderConnection = {},
            discoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = {},
                    onUpdateSearchQuery = {},
                    onToggleProviderFilter = {},
                    onClearProviderFilters = {},
                    onUpdateSortOption = {},
                ),
            onShowOpenRouterProvidersSheet = {},
            onNext = {},
            onPrevious = {},
        )
    }
}
