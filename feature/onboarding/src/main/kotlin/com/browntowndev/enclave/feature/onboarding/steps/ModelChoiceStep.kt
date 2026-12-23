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
private fun ModelChoiceCard(
    choice: ModelChoice,
    selectedModelChoice: ModelChoice,
    title: String,
    body: String,
    contentDescription: String,
    onModelChoiceSelected: (ModelChoice) -> Unit,
) {
    val isSelected = selectedModelChoice == choice
    val borderColor = enclaveBorderColor()
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor =
                        if (isSelected) {
                            EnclaveThemeAccessor.colors.accent
                        } else {
                            borderColor
                        },
                ).clickable { onModelChoiceSelected(choice) }
                .semantics { this.contentDescription = contentDescription }
                .padding(16.dp),
    ) {
        Text(
            text = title,
            style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color =
                if (isSelected) {
                    EnclaveThemeAccessor.colors.accent
                } else {
                    EnclaveThemeAccessor.colors.textPrimary
                },
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = body,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

private fun modelChoiceCanContinue(
    selectedModelChoice: ModelChoice,
    selectedProvider: ApiProviderUi?,
): Boolean =
    when (selectedModelChoice) {
        ModelChoice.LOCAL -> true
        ModelChoice.API -> selectedProvider != null
        ModelChoice.SET_UP_LATER -> true
        else -> false
    }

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

    val canContinue = modelChoiceCanContinue(selectedModelChoice, selectedProvider)

    ModelChoiceMainColumn(
        modifier = modifier,
        scrollState = scrollState,
        selectedModelChoice = selectedModelChoice,
        onModelChoiceSelected = onModelChoiceSelected,
        selectedProvider = selectedProvider,
        isConfigured = isConfigured,
        canContinue = canContinue,
        borderColor = borderColor,
        onProviderSelected = onProviderSelected,
        onConfigureSelected = { showConfigureStep = true },
        onPrevious = onPrevious,
        onContinueClick = {
            if (selectedModelChoice == ModelChoice.API && !isConfigured) {
                showConfigureStep = true
            } else {
                onNext()
            }
        },
    )
}

@Composable
private fun ModelChoiceMainColumn(
    modifier: Modifier,
    scrollState: androidx.compose.foundation.ScrollState,
    selectedModelChoice: ModelChoice,
    onModelChoiceSelected: (ModelChoice) -> Unit,
    selectedProvider: ApiProviderUi?,
    isConfigured: Boolean,
    canContinue: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
    onProviderSelected: (ApiProviderUi) -> Unit,
    onConfigureSelected: () -> Unit,
    onPrevious: () -> Unit,
    onContinueClick: () -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Scrollable content area
        ModelChoiceScrollableContent(
            scrollState = scrollState,
            selectedModelChoice = selectedModelChoice,
            onModelChoiceSelected = onModelChoiceSelected,
            selectedProvider = selectedProvider,
            isConfigured = isConfigured,
            borderColor = borderColor,
            onProviderSelected = onProviderSelected,
            onConfigureSelected = onConfigureSelected,
        )
        ModelChoiceStepBottomBar(
            canContinue = canContinue,
            onPrevious = onPrevious,
            onContinueClick = onContinueClick,
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ModelChoiceScrollableContent(
    scrollState: androidx.compose.foundation.ScrollState,
    selectedModelChoice: ModelChoice,
    onModelChoiceSelected: (ModelChoice) -> Unit,
    selectedProvider: ApiProviderUi?,
    isConfigured: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
    onProviderSelected: (ApiProviderUi) -> Unit,
    onConfigureSelected: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState),
    ) {
        ModelChoiceCardsColumn(
            selectedModelChoice = selectedModelChoice,
            onModelChoiceSelected = onModelChoiceSelected,
        )
        ApiProviderConfigurationSection(
            selectedModelChoice = selectedModelChoice,
            selectedProvider = selectedProvider,
            isConfigured = isConfigured,
            borderColor = borderColor,
            onProviderSelected = onProviderSelected,
            onConfigureSelected = onConfigureSelected,
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ModelChoiceCardsColumn(
    selectedModelChoice: ModelChoice,
    onModelChoiceSelected: (ModelChoice) -> Unit,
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

    ModelChoiceCard(
        choice = ModelChoice.LOCAL,
        selectedModelChoice = selectedModelChoice,
        title = "Use Local Models",
        body = "Runs entirely on your device. Secure, private, and no internet or API key required.",
        contentDescription = "Use Local Models",
        onModelChoiceSelected = onModelChoiceSelected,
    )

    Spacer(modifier = Modifier.height(16.dp))

    ModelChoiceCard(
        choice = ModelChoice.API,
        selectedModelChoice = selectedModelChoice,
        title = "Use an API Provider",
        body =
            "Connect to premium cloud-based providers (like OpenAI, xAI, " +
                "OpenRouter) for advanced capabilities.",
        contentDescription = "Use an API Provider",
        onModelChoiceSelected = onModelChoiceSelected,
    )

    Spacer(modifier = Modifier.height(16.dp))

    ModelChoiceCard(
        choice = ModelChoice.SET_UP_LATER,
        selectedModelChoice = selectedModelChoice,
        title = "Set Up Later",
        body = "Choose a local model or connect a provider in Settings when you're ready.",
        contentDescription = "Set up later in Settings",
        onModelChoiceSelected = onModelChoiceSelected,
    )
}

@Composable
private fun ApiProviderConfigurationSection(
    selectedModelChoice: ModelChoice,
    selectedProvider: ApiProviderUi?,
    isConfigured: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
    onProviderSelected: (ApiProviderUi) -> Unit,
    onConfigureSelected: () -> Unit,
) {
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
                    ApiProviderChoiceRow(
                        provider = provider,
                        isSelected = selectedProvider == provider,
                        isConfigured = isConfigured,
                        borderColor = borderColor,
                        onProviderSelected = onProviderSelected,
                        onConfigureSelected = onConfigureSelected,
                    )
                }
            }
        }
    }
}

private fun apiProviderChoiceLabel(provider: ApiProviderUi): String =
    if (provider == ApiProviderUi.OPENROUTER) {
        "${provider.displayName} (Recommended)"
    } else {
        provider.displayName
    }

@Composable
private fun apiProviderRowBackground(
    isSelected: Boolean,
    bgSelected: androidx.compose.ui.graphics.Color,
): androidx.compose.ui.graphics.Color =
    if (isSelected) bgSelected else EnclaveThemeAccessor.colors.surfaceRaised

@Composable
private fun apiProviderRowBorderColor(
    isSelected: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
): androidx.compose.ui.graphics.Color =
    if (isSelected) EnclaveThemeAccessor.colors.accent else borderColor

@Composable
private fun ApiProviderChoiceRow(
    provider: ApiProviderUi,
    isSelected: Boolean,
    isConfigured: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
    onProviderSelected: (ApiProviderUi) -> Unit,
    onConfigureSelected: () -> Unit,
) {
    val label = apiProviderChoiceLabel(provider)
    val bgSelected = EnclaveThemeAccessor.colors.accent.copy(alpha = 0.12f)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = apiProviderRowBackground(isSelected, bgSelected),
                    borderColor = apiProviderRowBorderColor(isSelected, borderColor),
                ).clickable {
                    onProviderSelected(provider)
                    if (isSelected) {
                        onConfigureSelected()
                    }
                }.semantics { contentDescription = label }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        ApiProviderRowLabel(label = label, isSelected = isSelected)
        if (isSelected) {
            ApiProviderConfigureAction(
                provider = provider,
                isConfigured = isConfigured,
                onConfigureSelected = onConfigureSelected,
            )
        }
    }
}

@Composable
private fun ApiProviderRowLabel(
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
private fun ApiProviderConfigureAction(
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
private fun ModelChoiceStepBottomBar(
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
