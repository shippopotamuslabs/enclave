@file:Suppress("LongParameterList", "MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.feature.onboarding.ModelChoice
import androidx.compose.runtime.saveable.rememberSaveable

@Composable
fun ModelChoiceStep(
    selectedModelChoice: ModelChoice,
    selectedProvider: ApiProviderUi?,
    apiModelAssetDraft: ApiModelAssetUi,
    apiModelPresetDraft: ApiModelConfigUi,
    apiModelDiscovery: ApiModelDiscoveryUiState,
    apiModelParameterSupport: ApiModelParameterSupportUi,
    connectionTestStatus: ApiConnectionTestStatus,
    apiKey: String,
    discoveryError: String?,
    openRouterEndpointsState: OpenRouterEndpointsUiState,
    isOpenRouterProvidersSheetOpen: Boolean,
    onModelChoiceSelected: (ModelChoice) -> Unit,
    onProviderSelected: (ApiProviderUi) -> Unit,
    onApiKeyChanged: (String) -> Unit,
    onApiModelAssetFieldChange: (ApiModelAssetUi) -> Unit,
    onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    onTestApiProviderConnection: () -> Unit,
    discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    onShowOpenRouterProvidersSheet: (Boolean) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = enclaveBorderColor()
    val scrollState = rememberScrollState()
    var showConfigureStep by rememberSaveable { mutableStateOf(false) }

    if (showConfigureStep && selectedProvider != null) {
        ApiProviderConfigureStep(
            asset = apiModelAssetDraft,
            preset = apiModelPresetDraft,
            parameterSupport = apiModelParameterSupport,
            discovery = apiModelDiscovery,
            connectionTestStatus = connectionTestStatus,
            apiKey = apiKey,
            discoveryError = discoveryError,
            openRouterEndpointsState = openRouterEndpointsState,
            isOpenRouterProvidersSheetOpen = isOpenRouterProvidersSheetOpen,
            discoveryCallbacks = discoveryCallbacks,
            onAssetChange = onApiModelAssetFieldChange,
            onApiKeyChange = onApiKeyChanged,
            onConfigChange = onApiModelConfigFieldChange,
            onTestConnection = onTestApiProviderConnection,
            onShowOpenRouterProvidersSheet = onShowOpenRouterProvidersSheet,
            onConfirm = { showConfigureStep = false },
            onBack = { showConfigureStep = false },
            modifier = modifier,
        )
        return
    }

    val isConfigured =
        apiProviderConfigureConfirmEnabled(
            asset = apiModelAssetDraft,
            preset = apiModelPresetDraft,
            parameterSupport = apiModelParameterSupport,
            apiKey = apiKey,
        )

    val canContinue =
        when (selectedModelChoice) {
            ModelChoice.LOCAL -> true
            ModelChoice.API -> selectedProvider != null
            ModelChoice.SET_UP_LATER -> true
            else -> false
        }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Scrollable content area
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
        ) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "CHOOSE YOUR MODEL SOURCE",
                style =
                    EnclaveThemeAccessor.spec.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = EnclaveThemeAccessor.spec.typography.onboardingHeadingLetterSpacing,
                    ),
                color = EnclaveThemeAccessor.colors.accent,
            )
            Spacer(modifier = Modifier.height(16.dp))

            // Local Models card
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .enclaveSurface(
                            backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                            borderColor =
                                if (selectedModelChoice == ModelChoice.LOCAL) {
                                    EnclaveThemeAccessor.colors.accent
                                } else {
                                    borderColor
                                },
                        ).clickable { onModelChoiceSelected(ModelChoice.LOCAL) }
                        .semantics { contentDescription = "Use Local Models" }
                        .padding(16.dp),
            ) {
                Text(
                    text = "Use Local Models",
                    style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color =
                        if (selectedModelChoice == ModelChoice.LOCAL) {
                            EnclaveThemeAccessor.colors.accent
                        } else {
                            EnclaveThemeAccessor.colors.textPrimary
                        },
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Runs entirely on your device. Secure, private, and no internet or API key required.",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // API Provider card
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .enclaveSurface(
                            backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                            borderColor =
                                if (selectedModelChoice == ModelChoice.API) {
                                    EnclaveThemeAccessor.colors.accent
                                } else {
                                    borderColor
                                },
                        ).clickable { onModelChoiceSelected(ModelChoice.API) }
                        .semantics { contentDescription = "Use an API Provider" }
                        .padding(16.dp),
            ) {
                Text(
                    text = "Use an API Provider",
                    style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color =
                        if (selectedModelChoice == ModelChoice.API) {
                            EnclaveThemeAccessor.colors.accent
                        } else {
                            EnclaveThemeAccessor.colors.textPrimary
                        },
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text =
                        "Connect to premium cloud-based providers (like OpenAI, xAI, " +
                            "OpenRouter) for advanced capabilities.",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Set up later card
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .enclaveSurface(
                            backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                            borderColor =
                                if (selectedModelChoice == ModelChoice.SET_UP_LATER) {
                                    EnclaveThemeAccessor.colors.accent
                                } else {
                                    borderColor
                                },
                        ).clickable { onModelChoiceSelected(ModelChoice.SET_UP_LATER) }
                        .semantics { contentDescription = "Set up later in Settings" }
                        .padding(16.dp),
            ) {
                Text(
                    text = "Set Up Later",
                    style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color =
                        if (selectedModelChoice == ModelChoice.SET_UP_LATER) {
                            EnclaveThemeAccessor.colors.accent
                        } else {
                            EnclaveThemeAccessor.colors.textPrimary
                        },
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Choose a local model or connect a provider in Settings when you're ready.",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }

            if (selectedModelChoice == ModelChoice.API) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "API PROVIDER CONFIGURATION",
                    style =
                        EnclaveThemeAccessor.spec.typography.titleSmall.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = EnclaveThemeAccessor.spec.typography.onboardingSubheadingLetterSpacing,
                        ),
                    color = EnclaveThemeAccessor.colors.accent,
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Provider selection panel
                EnclavePanel(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ApiProviderUi.entries.filter(ApiProviderUi::supportsChat).forEach { provider ->
                            val isSelected = selectedProvider == provider
                            val label =
                                if (provider == ApiProviderUi.OPENROUTER) {
                                    "${provider.displayName} (Recommended)"
                                } else {
                                    provider.displayName
                                }
                            val bgSelected = EnclaveThemeAccessor.colors.accent.copy(alpha = 0.12f)
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .enclaveSurface(
                                            backgroundColor = if (isSelected) bgSelected else EnclaveThemeAccessor.colors.surfaceRaised,
                                            borderColor = if (isSelected) EnclaveThemeAccessor.colors.accent else borderColor,
                                        ).clickable {
                                            onProviderSelected(provider)
                                            if (isSelected) {
                                                showConfigureStep = true
                                            }
                                        }.semantics { contentDescription = label }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = label,
                                    style =
                                        EnclaveThemeAccessor.spec.typography.bodyLarge.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                    color = if (isSelected) EnclaveThemeAccessor.colors.accent else EnclaveThemeAccessor.colors.textPrimary,
                                )
                                if (isSelected) {
                                    Text(
                                        text = if (isConfigured) "Configured" else "Configure",
                                        modifier =
                                            Modifier
                                                .clickable { showConfigureStep = true }
                                                .semantics { contentDescription = "Configure ${provider.displayName}" }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        style = EnclaveThemeAccessor.spec.typography.labelSmall,
                                        color = EnclaveThemeAccessor.colors.accent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }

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
                onClick = {
                    if (selectedModelChoice == ModelChoice.API) {
                        if (!isConfigured) {
                            showConfigureStep = true
                        } else {
                            onNext()
                        }
                    } else {
                        onNext()
                    }
                },
                enabled = canContinue,
                modifier = Modifier.weight(1.5f),
            )
        }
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
