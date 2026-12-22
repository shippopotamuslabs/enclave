package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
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
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
    val isKeySaved = selectedReusableCredential != null || draft.id.isNotEmpty()
    val discoveredTasksForModel =
        discovery.models
            .find { it.modelId == draft.modelName }
            ?.tasks
            .orEmpty()
    val locksTaskToggles =
        draft.provider.toDomain().locksMediaTaskToggles(discoveredTasksForModel.map { it.toDomain() }.toSet())

    MediaProviderField(draft = draft, onAssetChange = onAssetChange)

    MediaCapabilityField(draft = draft, onAssetChange = onAssetChange)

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

    val canFetchModels = !discovery.isLoading && (apiKey.isNotBlank() || isKeySaved)
    MediaModelSelectionSection(
        draft = draft,
        discovery = discovery,
        canFetchModels = canFetchModels,
        onAssetChange = onAssetChange,
        callbacks = discoveryCallbacks,
    )

    MediaBaseUrlField(draft = draft, onAssetChange = onAssetChange)

    MediaTaskTogglesSection(draft = draft, locksTaskToggles = locksTaskToggles, onAssetChange = onAssetChange)

    MediaUseAsDefaultRow(draft = draft, showUseAsDefault = showUseAsDefault, onAssetChange = onAssetChange)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaProviderField(
    draft: MediaProviderAssetUi,
    onAssetChange: (MediaProviderAssetUi) -> Unit,
) {
    EnclaveDropdownField(
        label = "API Provider",
        selectedOption = draft.provider.toDomain(),
        options = ApiProvider.entries.filter { it.supportsMediaGeneration },
        onOptionSelected = { provider ->
            onAssetChange(
                draft.copy(
                    provider = provider.toAssignmentUi(),
                    baseUrl = if (provider.showsMediaBaseUrlOverride()) draft.baseUrl else null,
                    modelName = "",
                    tasks = emptySet(),
                ),
            )
        },
        optionLabel = { it.displayName },
        modifier = Modifier.padding(top = 16.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaCapabilityField(
    draft: MediaProviderAssetUi,
    onAssetChange: (MediaProviderAssetUi) -> Unit,
) {
    EnclaveDropdownField(
        label = "Capability",
        selectedOption = draft.capability.toDomain(),
        options = MediaCapability.entries,
        onOptionSelected = { capability ->
            onAssetChange(
                draft.copy(
                    capability = capability.toAssignmentUi(),
                    modelName = "",
                    tasks = emptySet(),
                ),
            )
        },
        optionLabel = { it.displayName },
    )
}

@Composable
private fun MediaModelSelectionSection(
    draft: MediaProviderAssetUi,
    discovery: ApiModelDiscoveryUiState,
    canFetchModels: Boolean,
    onAssetChange: (MediaProviderAssetUi) -> Unit,
    callbacks: ModelDiscoveryFieldCallbacks,
) {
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
        callbacks = callbacks,
    )
}

@Composable
private fun MediaBaseUrlField(
    draft: MediaProviderAssetUi,
    onAssetChange: (MediaProviderAssetUi) -> Unit,
) {
    if (draft.provider.toDomain().showsMediaBaseUrlOverride()) {
        EnclaveOutlinedTextField(
            value = draft.baseUrl ?: "",
            onValueChange = { onAssetChange(draft.copy(baseUrl = it)) },
            label = { Text("Base URL (Optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MediaTaskTogglesSection(
    draft: MediaProviderAssetUi,
    locksTaskToggles: Boolean,
    onAssetChange: (MediaProviderAssetUi) -> Unit,
) {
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
            MediaTaskToggleRow(
                task = task,
                checked = task in draft.tasks,
                enabled = !locksTaskToggles,
                onCheckedChange = { checked ->
                    val newTasks = if (checked) draft.tasks + task else draft.tasks - task
                    onAssetChange(draft.copy(tasks = newTasks))
                },
            )
        }
    }
}

@Composable
private fun MediaTaskToggleRow(
    task: MediaTaskUi,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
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
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun MediaUseAsDefaultRow(
    draft: MediaProviderAssetUi,
    showUseAsDefault: Boolean,
    onAssetChange: (MediaProviderAssetUi) -> Unit,
) {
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
