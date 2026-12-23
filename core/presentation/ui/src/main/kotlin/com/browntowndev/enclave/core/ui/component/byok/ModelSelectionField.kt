package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveOutlinedTextFieldColors
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun DiscoveryTruncationNotice(isTruncated: Boolean) {
    if (!isTruncated) return
    Text(
        text = "Model list may be incomplete (provider catalog truncated). You can still enter a model ID manually.",
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.error,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 4.dp, end = 16.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSelectionField(
    config: ApiModelConfigUi,
    discovery: ApiModelDiscoveryUiState,
    canFetchModels: Boolean,
    onConfigChange: (ApiModelConfigUi) -> Unit,
    callbacks: ModelDiscoveryFieldCallbacks,
) {
    var showModelSelectionSheet by remember { mutableStateOf(false) }
    val hasModels = discovery.models.isNotEmpty()

    Column {
        ModelIdFieldBox(
            config = config,
            hasModels = hasModels,
            onConfigChange = onConfigChange,
            onOpenModelSelection = { showModelSelectionSheet = true },
        )
        ModelFieldHintText(discovery = discovery, hasModels = hasModels)
        DiscoveryTruncationNotice(isTruncated = discovery.isTruncated)
        ModelDiscoverButtonRow(
            isLoading = discovery.isLoading,
            hasModels = hasModels,
            canFetchModels = canFetchModels,
            onFetchModels = callbacks.onFetchModels,
        )
    }

    if (showModelSelectionSheet) {
        ModelSelectionBottomSheet(
            availableModels = discovery.models,
            filteredModels = discovery.filteredModels,
            searchQuery = discovery.searchQuery,
            providerFilters = discovery.providerFilters,
            sortOption = discovery.sortOption,
            onUpdateSearchQuery = callbacks.onUpdateSearchQuery,
            onToggleProviderFilter = callbacks.onToggleProviderFilter,
            onClearProviderFilters = callbacks.onClearProviderFilters,
            onUpdateSortOption = callbacks.onUpdateSortOption,
            onModelSelected = { selectedModelId ->
                onConfigChange(config.copy(modelId = selectedModelId))
            },
            onDismissRequest = { showModelSelectionSheet = false },
        )
    }
}

private fun modelFieldHint(
    isLoading: Boolean,
    modelCount: Int,
    hasModels: Boolean,
): String =
    when {
        isLoading -> "Fetching models..."
        hasModels -> "$modelCount models discovered"
        else -> "Load models for better configuration"
    }

@Composable
private fun ModelFieldHintText(
    discovery: ApiModelDiscoveryUiState,
    hasModels: Boolean,
) {
    Text(
        text = modelFieldHint(isLoading = discovery.isLoading, modelCount = discovery.models.size, hasModels = hasModels),
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 4.dp, end = 16.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelIdFieldBox(
    config: ApiModelConfigUi,
    hasModels: Boolean,
    onConfigChange: (ApiModelConfigUi) -> Unit,
    onOpenModelSelection: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (hasModels) Modifier.clickable { onOpenModelSelection() } else Modifier),
    ) {
        EnclaveOutlinedTextField(
            value = config.modelId,
            onValueChange = { onConfigChange(config.copy(modelId = it)) },
            readOnly = hasModels,
            enabled = !hasModels,
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Model")
                    if (!hasModels) {
                        Spacer(modifier = Modifier.width(4.dp))
                        PersistentTooltip(description = "Model discovery is optional. You can always enter a model ID manually.")
                    }
                }
            },
            placeholder = {
                Text(
                    if (!hasModels) {
                        "Type a model ID or load models"
                    } else {
                        "Type a model ID or choose one below"
                    },
                )
            },
            modifier = Modifier.fillMaxWidth(),
            colors = enclaveOutlinedTextFieldColors(),
            trailingIcon =
                if (hasModels) {
                    {
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Select Model",
                            tint = EnclaveThemeAccessor.colors.textMuted,
                        )
                    }
                } else {
                    null
                },
        )
    }
}

@Composable
private fun ModelDiscoverButtonRow(
    isLoading: Boolean,
    hasModels: Boolean,
    canFetchModels: Boolean,
    onFetchModels: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnclaveTextButton(
            onClick = onFetchModels,
            enabled = !isLoading && canFetchModels,
        ) {
            ModelDiscoverButtonContent(isLoading = isLoading, hasModels = hasModels)
        }
    }
}

@Composable
private fun ModelDiscoverButtonContent(
    isLoading: Boolean,
    hasModels: Boolean,
) {
    if (isLoading) {
        EnclaveCircularProgressIndicator(
            modifier = Modifier.padding(end = 8.dp).size(16.dp),
        )
        Text("Loading models\u2026")
    } else {
        Icon(
            imageVector = modelDiscoverIcon(hasModels),
            contentDescription = null,
            modifier =
                Modifier
                    .padding(end = 4.dp)
                    .size(16.dp),
        )
        Text(modelDiscoverLabel(hasModels))
    }
}

private fun modelDiscoverIcon(hasModels: Boolean): androidx.compose.ui.graphics.vector.ImageVector =
    if (hasModels) Icons.Default.Refresh else Icons.Default.AutoAwesome

private fun modelDiscoverLabel(hasModels: Boolean): String =
    if (!hasModels) "Discover Models" else "Refresh Models"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderModelSelectionField(
    modelId: String,
    discovery: ApiModelDiscoveryUiState,
    canFetchModels: Boolean,
    onModelIdChange: (String) -> Unit,
    callbacks: ModelDiscoveryFieldCallbacks,
) {
    ModelSelectionField(
        config = ApiModelConfigUi(modelId = modelId),
        discovery = discovery,
        canFetchModels = canFetchModels,
        onConfigChange = { onModelIdChange(it.modelId) },
        callbacks = callbacks,
    )
}

@Composable
fun VisionCapabilitySwitch(
    discoveredVisionCapability: Boolean?,
    config: ApiModelConfigUi,
    onConfigChange: (ApiModelConfigUi) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Vision Enabled",
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text =
                    when (discoveredVisionCapability) {
                        true -> "This model reports image input support, so vision is enabled automatically."
                        false -> "This model reports text-only input, so vision is disabled automatically."
                        null -> "Turn this on when the selected model can accept image input."
                    },
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = discoveredVisionCapability ?: config.isMultimodal,
            onCheckedChange = { onConfigChange(config.copy(isMultimodal = it)) },
            enabled = discoveredVisionCapability == null,
        )
    }
}
