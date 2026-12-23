package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.ByokCustomHeadersEditor
import com.browntowndev.enclave.core.ui.component.byok.CredentialsConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterProvidersBottomSheet
import com.browntowndev.enclave.core.ui.component.byok.PresetConfigurationForm
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Confirm-enable derivation mirroring the Settings BYOK host: credentials need
 * a display name plus a key (onboarding has no stored credentials), and the
 * preset needs its name, model, and the parameter-support-gated numeric
 * fields. Shared with the model-choice configured state.
 */
internal fun apiProviderConfigureConfirmEnabled(
    asset: ApiModelAssetUi,
    preset: ApiModelConfigUi,
    parameterSupport: ApiModelParameterSupportUi,
    apiKey: String,
): Boolean {
    val credentialsValid = asset.displayName.isNotBlank() && apiKey.isNotBlank()
    val maxTokensValid = !parameterSupport.supportsMaxTokens || preset.maxTokens.isNotBlank()
    val topKValid = !parameterSupport.supportsTopK || preset.topK.isNotBlank()
    val presetValid =
        preset.displayName.isNotBlank() &&
            preset.modelId.isNotBlank() &&
            preset.contextWindow.isNotBlank() &&
            maxTokensValid &&
            topKValid
    return credentialsValid && presetValid
}

/**
 * Full-screen BYOK configure step (ENC-724): hosts the exact shared Settings
 * forms inside the onboarding pager with a pinned CONFIRM footer (the
 * ProviderConfigureScaffold pattern — scrolling body + pinned footer), so
 * CONFIRM stays reachable at small heights, with the keyboard open, and with
 * long discovered-model lists. Confirming returns to model choice without
 * advancing the pager. Custom headers open as an inline sub-view.
 */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
private class ConfigureStepState(
    val asset: ApiModelAssetUi,
    val preset: ApiModelConfigUi,
    val parameterSupport: ApiModelParameterSupportUi,
    val discovery: ApiModelDiscoveryUiState,
    val connectionTestStatus: ApiConnectionTestStatus,
    val apiKey: String,
    val discoveryError: String?,
    val openRouterEndpointsState: OpenRouterEndpointsUiState,
    val isOpenRouterProvidersSheetOpen: Boolean,
)

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
private class ConfigureStepCallbacks(
    val onAssetChange: (ApiModelAssetUi) -> Unit,
    val onApiKeyChange: (String) -> Unit,
    val onConfigChange: (ApiModelConfigUi) -> Unit,
    val onTestConnection: () -> Unit,
    val onShowOpenRouterProvidersSheet: (Boolean) -> Unit,
    val onConfirm: () -> Unit,
    val onBack: () -> Unit,
    val discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    val onNavigateToCustomHeaders: () -> Unit,
)

@Suppress("LongParameterList")
@Composable
fun ApiProviderConfigureStep(
    asset: ApiModelAssetUi,
    preset: ApiModelConfigUi,
    parameterSupport: ApiModelParameterSupportUi,
    discovery: ApiModelDiscoveryUiState,
    connectionTestStatus: ApiConnectionTestStatus,
    apiKey: String,
    discoveryError: String?,
    openRouterEndpointsState: OpenRouterEndpointsUiState,
    isOpenRouterProvidersSheetOpen: Boolean,
    discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    onAssetChange: (ApiModelAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onConfigChange: (ApiModelConfigUi) -> Unit,
    onTestConnection: () -> Unit,
    onShowOpenRouterProvidersSheet: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCustomHeaders by rememberSaveable { mutableStateOf(false) }
    val stepState =
        ConfigureStepState(
            asset = asset,
            preset = preset,
            parameterSupport = parameterSupport,
            discovery = discovery,
            connectionTestStatus = connectionTestStatus,
            apiKey = apiKey,
            discoveryError = discoveryError,
            openRouterEndpointsState = openRouterEndpointsState,
            isOpenRouterProvidersSheetOpen = isOpenRouterProvidersSheetOpen,
        )
    val stepCallbacks =
        ConfigureStepCallbacks(
            onAssetChange = onAssetChange,
            onApiKeyChange = onApiKeyChange,
            onConfigChange = onConfigChange,
            onTestConnection = onTestConnection,
            onShowOpenRouterProvidersSheet = onShowOpenRouterProvidersSheet,
            onConfirm = onConfirm,
            onBack = onBack,
            discoveryCallbacks = discoveryCallbacks,
            onNavigateToCustomHeaders = { showCustomHeaders = true },
        )

    BackHandler(enabled = showCustomHeaders) { showCustomHeaders = false }

    if (showCustomHeaders) {
        ConfigureCustomHeadersSection(
            modifier = modifier,
            preset = preset,
            onConfigChange = onConfigChange,
            onClose = { showCustomHeaders = false },
        )
        return
    }

    BackHandler(enabled = !showCustomHeaders) { onBack() }

    ConfigureStepMain(modifier = modifier, state = stepState, callbacks = stepCallbacks)
}

@Composable
private fun ConfigureCustomHeadersSection(
    modifier: Modifier,
    preset: ApiModelConfigUi,
    onConfigChange: (ApiModelConfigUi) -> Unit,
    onClose: () -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        ConfigureStepHeader(title = "Custom Headers", onBack = onClose)
        ByokCustomHeadersEditor(
            headers = preset.customHeaders,
            topPadding = 0.dp,
            onDone = onClose,
            onAddHeader = {
                onConfigChange(preset.copy(customHeaders = preset.customHeaders + CustomHeaderUi()))
            },
            onDeleteHeader = { index ->
                onConfigChange(
                    preset.copy(
                        customHeaders = preset.customHeaders.filterIndexed { i, _ -> i != index },
                    ),
                )
            },
            onHeaderChange = { index, header ->
                onConfigChange(
                    preset.copy(
                        customHeaders =
                            preset.customHeaders.mapIndexed { i, old -> if (i == index) header else old },
                    ),
                )
            },
        )
    }
}

@Composable
private fun ConfigureStepMain(
    modifier: Modifier,
    state: ConfigureStepState,
    callbacks: ConfigureStepCallbacks,
) {
    Column(modifier = modifier.fillMaxSize()) {
        ConfigureStepHeader(
            title = "Configure ${state.asset.provider.displayName}",
            onBack = callbacks.onBack,
        )
        ConfigureStepScrollableColumn(state = state, callbacks = callbacks)
        ConfigureStepConfirmButton(state = state, callbacks = callbacks)
    }
    ConfigureStepOpenRouterSheet(state = state, callbacks = callbacks)
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ConfigureStepScrollableColumn(
    state: ConfigureStepState,
    callbacks: ConfigureStepCallbacks,
) {
    Column(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Spacer(modifier = Modifier.height(4.dp))
        CredentialsConfigurationForm(
            asset = state.asset,
            reusableCredentials = emptyList(),
            selectedReusableCredential = null,
            apiKey = state.apiKey,
            connectionTestStatus = state.connectionTestStatus,
            onAssetChange = callbacks.onAssetChange,
            onApiKeyChange = callbacks.onApiKeyChange,
            onSelectReusableCredential = {},
            onTestConnection = callbacks.onTestConnection,
        )
        PresetConfigurationForm(
            provider = state.asset.provider,
            parameterSupport = state.parameterSupport,
            config = state.preset,
            selectedModelMetadata = state.discovery.models.find { it.modelId == state.preset.modelId },
            discovery = state.discovery,
            canFetchModels = !state.discovery.isLoading && state.apiKey.isNotBlank(),
            onConfigChange = callbacks.onConfigChange,
            onNavigateToCustomHeaders = callbacks.onNavigateToCustomHeaders,
            discoveryCallbacks = callbacks.discoveryCallbacks,
            onShowOpenRouterProvidersSheet = { callbacks.onShowOpenRouterProvidersSheet(true) },
        )
        state.discoveryError?.let { error ->
            Text(
                text = error,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.error,
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun ConfigureStepConfirmButton(
    state: ConfigureStepState,
    callbacks: ConfigureStepCallbacks,
) {
    EnclavePrimaryButton(
        text = "CONFIRM",
        onClick = callbacks.onConfirm,
        enabled = apiProviderConfigureConfirmEnabled(state.asset, state.preset, state.parameterSupport, state.apiKey),
        modifier =
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                .padding(bottom = 20.dp),
    )
}

@Composable
private fun ConfigureStepOpenRouterSheet(
    state: ConfigureStepState,
    callbacks: ConfigureStepCallbacks,
) {
    if (state.isOpenRouterProvidersSheetOpen) {
        OpenRouterProvidersBottomSheet(
            openRouterEndpointsState = state.openRouterEndpointsState,
            selectedPreferredProvider = state.preset.openRouterRouting.preferredProvider,
            onSelectPreferredProvider = { providerSlug ->
                val routing =
                    if (providerSlug.isNullOrBlank()) {
                        state.preset.openRouterRouting.copy(preferredProvider = null, allowFallbacks = true)
                    } else {
                        state.preset.openRouterRouting.copy(preferredProvider = providerSlug, allowFallbacks = false)
                    }
                callbacks.onConfigChange(state.preset.copy(openRouterRouting = routing))
            },
            onDismissRequest = { callbacks.onShowOpenRouterProvidersSheet(false) },
        )
    }
}

@Composable
internal fun ConfigureStepHeader(
    title: String,
    onBack: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EnclaveIconButton(
            onClick = onBack,
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back",
        )
        Text(
            text = title,
            style = EnclaveThemeAccessor.spec.typography.titleLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
    }
}
