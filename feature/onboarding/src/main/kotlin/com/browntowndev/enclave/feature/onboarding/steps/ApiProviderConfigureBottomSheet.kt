package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiProviderConfigureBottomSheet(
    provider: ApiProviderUi,
    apiKey: String,
    baseUrl: String,
    discoveredModels: List<DiscoveredApiModelUi>,
    selectedModelId: String,
    isDiscoveringModels: Boolean,
    discoveryError: String?,
    onApiKeyChanged: (String) -> Unit,
    onBaseUrlChanged: (String) -> Unit,
    onDiscoverModels: () -> Unit,
    onModelSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
    ) {
        ApiProviderConfigureSheetContent(
            provider = provider,
            apiKey = apiKey,
            baseUrl = baseUrl,
            discoveredModels = discoveredModels,
            selectedModelId = selectedModelId,
            isDiscoveringModels = isDiscoveringModels,
            discoveryError = discoveryError,
            onApiKeyChanged = onApiKeyChanged,
            onBaseUrlChanged = onBaseUrlChanged,
            onDiscoverModels = onDiscoverModels,
            onModelSelected = onModelSelected,
            onDismiss = onDismiss,
            onSave = onSave,
        )
    }
}

/**
 * Sheet body without the live modal wrapper (ENC-440): extracted so the
 * screenshot suite can stage it on the shared ENC-444 staged-sheet harness
 * (a live sheet records blank in the preview harness). Rendering is
 * identical to the pre-extraction body.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApiProviderConfigureSheetContent(
    provider: ApiProviderUi,
    apiKey: String,
    baseUrl: String,
    discoveredModels: List<DiscoveredApiModelUi>,
    selectedModelId: String,
    isDiscoveringModels: Boolean,
    discoveryError: String?,
    onApiKeyChanged: (String) -> Unit,
    onBaseUrlChanged: (String) -> Unit,
    onDiscoverModels: () -> Unit,
    onModelSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    val borderColor = enclaveBorderColor()

    EnclaveSheetHeader(
        title = "Configure ${provider.displayName}",
        subtitle = "Set up API credentials and select a model preset.",
        onDismiss = onDismiss,
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
    ) {
        EnclaveApiKeyField(
            label = "Enter API Key",
            value = apiKey,
            onValueChange = onApiKeyChanged,
            keyPresent = false,
            modifier = Modifier.fillMaxWidth(),
        )

        EnclaveOutlinedTextField(
            value = baseUrl,
            onValueChange = onBaseUrlChanged,
            label = { Text("Base URL (Optional)") },
            modifier = Modifier.fillMaxWidth(),
        )

        EnclavePrimaryButton(
            text = if (isDiscoveringModels) "DISCOVERING..." else "DISCOVER MODELS",
            onClick = onDiscoverModels,
            enabled = !isDiscoveringModels && apiKey.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )

        discoveryError?.let {
            Text(
                text = it,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        EnclaveOutlinedTextField(
            value = selectedModelId,
            onValueChange = onModelSelected,
            label = { Text("Model ID") },
            placeholder = { Text("Type a model ID or pick one below") },
            modifier = Modifier.fillMaxWidth(),
        )

        if (discoveredModels.isNotEmpty()) {
            Text(
                text = "SELECT MODEL",
                style = EnclaveThemeAccessor.spec.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = EnclaveThemeAccessor.colors.textPrimary,
            )

            EnclavePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    discoveredModels.forEach { model ->
                        val isSelected = selectedModelId == model.modelId
                        val bgSelected = EnclaveThemeAccessor.colors.accent.copy(alpha = 0.12f)
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .enclaveSurface(
                                        backgroundColor = if (isSelected) bgSelected else EnclaveThemeAccessor.colors.surfaceRaised,
                                        borderColor = if (isSelected) EnclaveThemeAccessor.colors.accent else borderColor,
                                    ).clickable { onModelSelected(model.modelId) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = model.modelId,
                                style =
                                    EnclaveThemeAccessor.spec.typography.bodyLarge.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                color = if (isSelected) EnclaveThemeAccessor.colors.accent else EnclaveThemeAccessor.colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        EnclavePrimaryButton(
            text = "SAVE & CONTINUE",
            onClick = onSave,
            enabled = apiKey.isNotBlank() && selectedModelId.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
