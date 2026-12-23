@file:Suppress("LongParameterList", "MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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

@Composable
internal fun ModelChoiceCard(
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
