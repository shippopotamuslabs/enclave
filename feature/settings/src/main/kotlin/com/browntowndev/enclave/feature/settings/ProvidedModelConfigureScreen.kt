package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointNameSlug
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointStatus
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterModelEndpointUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterProvidersBottomSheet
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterRoutingCard
import com.browntowndev.enclave.core.ui.component.byok.endpointPricingLabel
import com.browntowndev.enclave.core.ui.component.byok.endpointStatus
import com.browntowndev.enclave.core.ui.component.byok.endpointStatusLabel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold
import com.browntowndev.enclave.core.ui.component.enclave.DataCollectionChip
import com.browntowndev.enclave.core.ui.component.enclave.ProvidersDownChip
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Route entry for the Provided model detail screen (ENC-1077). */
@Composable
internal fun ProvidedModelConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: ProvidedModelConfigureViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ProvidedModelConfigureScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onRoutingChange = viewModel::onRoutingChange,
        onShowProvidersSheet = { viewModel.onShowProvidersSheet(true) },
        onSelectPreferredProvider = viewModel::onSelectPreferredProvider,
        onDismissProvidersSheet = { viewModel.onShowProvidersSheet(false) },
        onSave = { viewModel.save(onSuccess = onNavigateBack) },
    )
}

/**
 * Per-model Provided detail screen (ENC-1077): endpoints from the merged
 * catalog plus the shared OpenRouter routing controls. Backed by the
 * shared configure scaffold; no catalog fetch happens here.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun ProvidedModelConfigureScreen(
    uiState: ProvidedModelConfigureUiState,
    onNavigateBack: () -> Unit,
    onRoutingChange: (com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi) -> Unit,
    onShowProvidersSheet: () -> Unit,
    onSelectPreferredProvider: (String?) -> Unit,
    onDismissProvidersSheet: () -> Unit,
    onSave: () -> Unit,
) {
    EnclaveProviderConfigureScaffold(
        title = uiState.displayName.ifBlank { "Model" },
        saveText = "Save",
        saveEnabled = uiState.isFound,
        onNavigateBack = onNavigateBack,
        onSave = onSave,
    ) {
        if (!uiState.isFound) {
            Text(
                text = "Model not found.",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.testTag("providedModelNotFound"),
            )
        } else {
            ProvidedModelHeader(uiState)
            OpenRouterRoutingCard(
                routing = uiState.routing,
                onRoutingChange = onRoutingChange,
                canSelectTargetProvider = uiState.endpoints.isNotEmpty(),
                onShowProvidersSheet = onShowProvidersSheet,
            )
            ProvidedEndpointsSection(uiState.endpoints)
        }
    }
    if (uiState.showProvidersSheet) {
        OpenRouterProvidersBottomSheet(
            openRouterEndpointsState = OpenRouterEndpointsUiState(endpoints = uiState.endpoints),
            selectedPreferredProvider = uiState.routing.preferredProvider,
            onSelectPreferredProvider = onSelectPreferredProvider,
            onDismissRequest = onDismissProvidersSheet,
        )
    }
}

@Composable
private fun ProvidedModelHeader(uiState: ProvidedModelConfigureUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
        Text(
            text = uiState.modelId,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        val detailLines =
            listOfNotNull(
                uiState.priceLabel.takeIf { it.isNotEmpty() },
                uiState.contextLabel.takeIf { it.isNotEmpty() },
                uiState.capabilityLabel.takeIf { it.isNotEmpty() },
            )
        ModelDetailLines(detailLines)
        if (uiState.allProvidersDown) {
            ProvidersDownChip(modifier = Modifier.padding(top = ShippopotamusSpacing.s4))
        }
        if (uiState.requiresDataCollection) {
            DataCollectionChip(modifier = Modifier.padding(top = ShippopotamusSpacing.s4))
        }
    }
}

@Composable
private fun ProvidedEndpointsSection(endpoints: List<OpenRouterModelEndpointUi>) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8)) {
        Text(
            text = "Providers",
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        if (endpoints.isEmpty()) {
            Text(
                text = "No providers returned for this model.",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        endpoints.forEach { endpoint ->
            ProvidedEndpointRow(endpoint)
        }
    }
}

@Composable
private fun ProvidedEndpointRow(endpoint: OpenRouterModelEndpointUi) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            OpenRouterEndpointNameSlug(
                endpoint = endpoint,
                nameStyle = EnclaveThemeAccessor.spec.typography.titleMedium,
                verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
            )
            Text(
                text = endpointPricingLabel(endpoint),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Text(
            text = endpoint.endpointStatusLabel(),
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            color =
                if (endpoint.endpointStatus() == OpenRouterEndpointStatus.DOWN) {
                    EnclaveThemeAccessor.colors.error
                } else {
                    EnclaveThemeAccessor.colors.textPrimary
                },
        )
    }
}
