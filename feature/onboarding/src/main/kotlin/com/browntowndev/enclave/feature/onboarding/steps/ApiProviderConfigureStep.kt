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

    BackHandler(enabled = showCustomHeaders) { showCustomHeaders = false }

    if (showCustomHeaders) {
        Column(modifier = modifier.fillMaxSize()) {
            ConfigureStepHeader(title = "Custom Headers", onBack = { showCustomHeaders = false })
            ByokCustomHeadersEditor(
                headers = preset.customHeaders,
                topPadding = 0.dp,
                onDone = { showCustomHeaders = false },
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
        return
    }

    BackHandler(enabled = !showCustomHeaders) { onBack() }

    Column(modifier = modifier.fillMaxSize()) {
        ConfigureStepHeader(
            title = "Configure ${asset.provider.displayName}",
            onBack = onBack,
        )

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
                asset = asset,
                reusableCredentials = emptyList(),
                selectedReusableCredential = null,
                apiKey = apiKey,
                connectionTestStatus = connectionTestStatus,
                onAssetChange = onAssetChange,
                onApiKeyChange = onApiKeyChange,
                onSelectReusableCredential = {},
                onTestConnection = onTestConnection,
            )

            PresetConfigurationForm(
                provider = asset.provider,
                parameterSupport = parameterSupport,
                config = preset,
                selectedModelMetadata = discovery.models.find { it.modelId == preset.modelId },
                discovery = discovery,
                canFetchModels = !discovery.isLoading && apiKey.isNotBlank(),
                onConfigChange = onConfigChange,
                onNavigateToCustomHeaders = { showCustomHeaders = true },
                discoveryCallbacks = discoveryCallbacks,
                onShowOpenRouterProvidersSheet = { onShowOpenRouterProvidersSheet(true) },
            )

            discoveryError?.let { error ->
                Text(
                    text = error,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.error,
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
        }

        EnclavePrimaryButton(
            text = "CONFIRM",
            onClick = onConfirm,
            enabled = apiProviderConfigureConfirmEnabled(asset, preset, parameterSupport, apiKey),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                    .padding(bottom = 20.dp),
        )
    }

    if (isOpenRouterProvidersSheetOpen) {
        OpenRouterProvidersBottomSheet(
            openRouterEndpointsState = openRouterEndpointsState,
            selectedPreferredProvider = preset.openRouterRouting.preferredProvider,
            onSelectPreferredProvider = { providerSlug ->
                val routing =
                    if (providerSlug.isNullOrBlank()) {
                        preset.openRouterRouting.copy(preferredProvider = null, allowFallbacks = true)
                    } else {
                        preset.openRouterRouting.copy(preferredProvider = providerSlug, allowFallbacks = false)
                    }
                onConfigChange(preset.copy(openRouterRouting = routing))
            },
            onDismissRequest = { onShowOpenRouterProvidersSheet(false) },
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
