package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * Shared Settings media-provider form body (extracted from
 * MediaConfigureScreen): provider/capability pickers, reusable-credential
 * key section, display name, model discovery/selection with task sync,
 * OpenAI base-URL override, task toggles, and use-as-default. Hosts own
 * chrome, save enablement, and persistence.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaConfigurationForm(
    draft: MediaProviderAssetUi,
    discovery: ApiModelDiscoveryUiState,
    reusableCredentials: List<ReusableApiCredentialUi>,
    selectedReusableCredential: ReusableApiCredentialUi?,
    apiKey: String,
    onAssetChange: (MediaProviderAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    showUseAsDefault: Boolean = true,
) {
    var providerDropdownExpanded by remember { mutableStateOf(false) }
    var capabilityDropdownExpanded by remember { mutableStateOf(false) }
    val isKeySaved = selectedReusableCredential != null || draft.id.isNotEmpty()
    val discoveredTasksForModel =
        discovery.models
            .find { it.modelId == draft.modelName }
            ?.tasks
            .orEmpty()
    val locksTaskToggles =
        draft.provider.toDomain().locksMediaTaskToggles(discoveredTasksForModel.map { it.toDomain() }.toSet())

    // Provider Selection
    ExposedDropdownMenuBox(
        expanded = providerDropdownExpanded,
        onExpandedChange = { providerDropdownExpanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        EnclaveOutlinedTextField(
            value = draft.provider.displayName,
            onValueChange = {},
            readOnly = true,
            label = { Text("API Provider") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerDropdownExpanded) },
            modifier =
                Modifier
                    .padding(top = 16.dp)
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = providerDropdownExpanded,
            onDismissRequest = { providerDropdownExpanded = false },
            modifier = Modifier.enclaveMenuSurface(),
        ) {
            listOf(ApiProvider.OPENAI, ApiProvider.XAI, ApiProvider.GOOGLE, ApiProvider.FAL).forEach { provider ->
                DropdownMenuItem(
                    text = { Text(provider.displayName) },
                    onClick = {
                        onAssetChange(
                            draft.copy(
                                provider = provider.toAssignmentUi(),
                                baseUrl = if (provider.showsMediaBaseUrlOverride()) draft.baseUrl else null,
                            ),
                        )
                        providerDropdownExpanded = false
                    },
                )
            }
        }
    }

    // Capability Selection
    ExposedDropdownMenuBox(
        expanded = capabilityDropdownExpanded,
        onExpandedChange = { capabilityDropdownExpanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        EnclaveOutlinedTextField(
            value = draft.capability.toDomain().displayName,
            onValueChange = {},
            readOnly = true,
            label = { Text("Capability") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = capabilityDropdownExpanded) },
            modifier =
                Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = capabilityDropdownExpanded,
            onDismissRequest = { capabilityDropdownExpanded = false },
            modifier = Modifier.enclaveMenuSurface(),
        ) {
            MediaCapability.entries.forEach { capability ->
                DropdownMenuItem(
                    text = { Text(capability.displayName) },
                    onClick = {
                        onAssetChange(draft.copy(capability = capability.toAssignmentUi()))
                        capabilityDropdownExpanded = false
                    },
                )
            }
        }
    }

    val canUseStoredCredential = draft.id.isEmpty() && reusableCredentials.isNotEmpty()

    ApiKeyWithReuseSection(
        reusableCredentials = reusableCredentials,
        selectedReusableCredential = selectedReusableCredential,
        canUseStoredCredential = canUseStoredCredential,
        apiKey = apiKey,
        keyPresent = isKeySaved,
        onApiKeyChange = onApiKeyChange,
        onSelectReusableCredential = onSelectReusableApiCredential,
    )

    // Display Name
    EnclaveOutlinedTextField(
        value = draft.displayName,
        onValueChange = { onAssetChange(draft.copy(displayName = it)) },
        label = { Text("Display Name (e.g. OpenAI Images 2)") },
        modifier = Modifier.fillMaxWidth(),
    )

    // Model ID
    val canFetchModels = !discovery.isLoading && (apiKey.isNotBlank() || isKeySaved)
    ModelSelectionField(
        config = ApiModelConfigUi(modelId = draft.modelName),
        discovery = discovery,
        canFetchModels = canFetchModels,
        onConfigChange = { updatedConfig ->
            val discoveredModel =
                discovery.models
                    .find { it.modelId == updatedConfig.modelId }
            val tasks = discoveredModel?.tasks ?: emptySet()
            onAssetChange(
                draft.copy(
                    modelName = updatedConfig.modelId,
                    tasks = tasks,
                ),
            )
        },
        callbacks =
            ModelDiscoveryFieldCallbacks(
                onFetchModels = discoveryCallbacks.onFetchModels,
                onUpdateSearchQuery = discoveryCallbacks.onUpdateSearchQuery,
                onToggleProviderFilter = discoveryCallbacks.onToggleProviderFilter,
                onClearProviderFilters = discoveryCallbacks.onClearProviderFilters,
                onUpdateSortOption = discoveryCallbacks.onUpdateSortOption,
            ),
    )

    if (draft.provider.toDomain().showsMediaBaseUrlOverride()) {
        EnclaveOutlinedTextField(
            value = draft.baseUrl ?: "",
            onValueChange = { onAssetChange(draft.copy(baseUrl = it)) },
            label = { Text("Base URL (Optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (draft.capability.toDomain().requiresMediaTaskSelection()) {
        Text(
            text = "Supported Tasks",
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
        )
        val relevantTasks = MediaTaskUi.entries.filter { it.toDomain().kind == draft.capability.toDomain() }
        relevantTasks.forEach { task ->
            val isChecked = task in draft.tasks
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = mediaTaskDisplayLabel(task.toDomain()),
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                Switch(
                    checked = isChecked,
                    onCheckedChange = { checked ->
                        val newTasks = if (checked) draft.tasks + task else draft.tasks - task
                        onAssetChange(draft.copy(tasks = newTasks))
                    },
                    enabled = !locksTaskToggles,
                )
            }
        }
    }

    // Use as Default Toggle
    if (showUseAsDefault) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Use as Default",
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Set this as the default model for ${draft.capability.toDomain().displayName.lowercase()} generation.",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = draft.useAsDefault,
            onCheckedChange = { onAssetChange(draft.copy(useAsDefault = it)) },
        )
    }
    }

}
