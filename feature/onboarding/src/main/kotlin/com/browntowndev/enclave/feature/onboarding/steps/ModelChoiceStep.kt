// ENC-1413 (MagicNumber): retained from the Part files; dp dimensions are idiomatic Compose layout values in this step ui.
@file:Suppress("MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.feature.onboarding.ModelChoice
import androidx.compose.runtime.saveable.rememberSaveable

internal data class ModelChoiceCardArgs(
    val choice: ModelChoice,
    val selectedModelChoice: ModelChoice,
    val title: String,
    val body: String,
    val contentDescription: String,
    val onModelChoiceSelected: (ModelChoice) -> Unit,
)

@Composable
internal fun ModelChoiceCard(args: ModelChoiceCardArgs) {
    val choice = args.choice
    val onModelChoiceSelected = args.onModelChoiceSelected
    val isSelected = args.selectedModelChoice == choice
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
                .semantics { this.contentDescription = args.contentDescription }
                .padding(16.dp),
    ) {
        Text(
            text = args.title,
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
            text = args.body,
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

// ENC-1413 (LongParameterList, 21 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
        ModelChoiceMainColumnArgs(
            modifier,
            ModelChoiceScrollableContentArgs(
                scrollState, selectedModelChoice, onModelChoiceSelected,
                ApiProviderConfigurationSectionArgs(
                    selectedModelChoice, selectedProvider, isConfigured, borderColor, onProviderSelected,
                ) { showConfigureStep = true },
            ),
            canContinue, onPrevious,
        ) {
            if (selectedModelChoice == ModelChoice.API && !isConfigured) showConfigureStep = true else onNext()
        },
    )
}

internal data class ModelChoiceMainColumnArgs(
    val modifier: Modifier,
    val scrollableContentArgs: ModelChoiceScrollableContentArgs,
    val canContinue: Boolean,
    val onPrevious: () -> Unit,
    val onContinueClick: () -> Unit,
)

@Composable
private fun ModelChoiceMainColumn(args: ModelChoiceMainColumnArgs) {
    Column(
        modifier =
            args.modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Scrollable content area
        ModelChoiceScrollableContent(args.scrollableContentArgs)
        ModelChoiceStepBottomBar(
            canContinue = args.canContinue,
            onPrevious = args.onPrevious,
            onContinueClick = args.onContinueClick,
        )
    }
}

internal data class ModelChoiceScrollableContentArgs(
    val scrollState: androidx.compose.foundation.ScrollState,
    val selectedModelChoice: ModelChoice,
    val onModelChoiceSelected: (ModelChoice) -> Unit,
    val providerSectionArgs: ApiProviderConfigurationSectionArgs,
)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ModelChoiceScrollableContent(
    args: ModelChoiceScrollableContentArgs,
) {
    Column(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(args.scrollState),
    ) {
        ModelChoiceCardsColumn(
            selectedModelChoice = args.selectedModelChoice,
            onModelChoiceSelected = args.onModelChoiceSelected,
        )
        ApiProviderConfigurationSection(args.providerSectionArgs)
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
internal fun ModelChoiceCardsColumn(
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
        ModelChoiceCardArgs(
            choice = ModelChoice.LOCAL,
            selectedModelChoice = selectedModelChoice,
            title = "Use Local Models",
            body = "Runs entirely on your device. Secure, private, and no internet or API key required.",
            contentDescription = "Use Local Models",
            onModelChoiceSelected = onModelChoiceSelected,
        ),
    )

    Spacer(modifier = Modifier.height(16.dp))

    ModelChoiceCard(
        ModelChoiceCardArgs(
            choice = ModelChoice.API,
            selectedModelChoice = selectedModelChoice,
            title = "Use an API Provider",
            body =
                "Connect to premium cloud-based providers (like OpenAI, xAI, " +
                    "OpenRouter) for advanced capabilities.",
            contentDescription = "Use an API Provider",
            onModelChoiceSelected = onModelChoiceSelected,
        ),
    )

    Spacer(modifier = Modifier.height(16.dp))

    ModelChoiceCard(
        ModelChoiceCardArgs(
            choice = ModelChoice.SET_UP_LATER,
            selectedModelChoice = selectedModelChoice,
            title = "Set Up Later",
            body = "Choose a local model or connect a provider in Settings when you're ready.",
            contentDescription = "Set up later in Settings",
            onModelChoiceSelected = onModelChoiceSelected,
        ),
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
