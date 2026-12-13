package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiKeyWithReuseSection
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.ModelSelectionField
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.collect

@Composable
internal fun MediaConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val handleBack: () -> Unit = {
        viewModel.onBackToMediaList()
        onNavigateBack()
    }

    MediaConfigureScreen(
        uiState = uiState,
        apiKey = uiState.currentApiKey,
        onNavigateBack = handleBack,
        onMediaAssetFieldChange = viewModel::onMediaAssetFieldChange,
        onApiKeyChange = viewModel::onApiKeyChange,
        onSelectReusableApiCredential = viewModel::onSelectReusableMediaApiCredential,
        onFetchMediaModels = viewModel::onFetchMediaModels,
        onUpdateModelSearchQuery = viewModel::onUpdateMediaModelSearchQuery,
        onToggleModelProviderFilter = viewModel::onToggleMediaModelProviderFilter,
        onClearModelProviderFilters = viewModel::onClearMediaModelProviderFilters,
        onUpdateModelSortOption = viewModel::onUpdateMediaModelSortOption,
        onSaveMediaProvider = {
            viewModel.onSaveMediaProvider(onSuccess = {
                viewModel.onBackToMediaList()
                onNavigateBack()
            })
        },
        snackbarHostState = snackbarHostState,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaConfigureScreen(
    uiState: SettingsUiState,
    apiKey: String,
    onNavigateBack: () -> Unit,
    onMediaAssetFieldChange: (MediaProviderAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    onFetchMediaModels: () -> Unit,
    onUpdateModelSearchQuery: (String) -> Unit,
    onToggleModelProviderFilter: (String) -> Unit,
    onClearModelProviderFilters: () -> Unit,
    onUpdateModelSortOption: (ModelSortOption) -> Unit,
    onSaveMediaProvider: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val draft = uiState.mediaProviderEditor.assetDraft ?: MediaProviderAssetUi()
    val isKeySaved = uiState.mediaProviderEditor.selectedReusableCredential != null || draft.id.isNotEmpty()
    var providerDropdownExpanded by remember { mutableStateOf(false) }
    var capabilityDropdownExpanded by remember { mutableStateOf(false) }

    val isSaveEnabled =
        isMediaProviderSaveEnabled(
            displayName = draft.displayName,
            modelName = draft.modelName,
            capability = draft.capability.toDomain(),
            tasks = draft.tasks.map { it.toDomain() }.toSet(),
            apiKeyPresent = apiKey.isNotBlank() || isKeySaved,
        )
    val discoveredTasksForModel =
        uiState.mediaProviderEditor.discovery.models
            .find { it.modelId == draft.modelName }
            ?.tasks
            .orEmpty()
    val locksTaskToggles = draft.provider.toDomain().locksMediaTaskToggles(discoveredTasksForModel.map { it.toDomain() }.toSet())

    ProviderConfigureScaffold(
        title = "Media Generation Models",
        saveText = "Save Media Provider",
        saveEnabled = isSaveEnabled,
        onNavigateBack = onNavigateBack,
        onSave = onSaveMediaProvider,
        snackbarHostState = snackbarHostState,
    ) {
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
                            onMediaAssetFieldChange(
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
                            onMediaAssetFieldChange(draft.copy(capability = capability.toAssignmentUi()))
                            capabilityDropdownExpanded = false
                        },
                    )
                }
            }
        }

        val reusableCredentials =
            reusableCredentialsForProvider(
                provider = draft.provider,
                apiAssets = uiState.apiProvidersSheet.assets,
                mediaAssets = uiState.mediaProvidersSheet.assets,
                ttsAssets = uiState.ttsProvidersSheet.assets,
                excludeMediaProviderId = draft.id.takeIf { it.isNotEmpty() },
            )
        val canUseStoredCredential = draft.id.isEmpty() && reusableCredentials.isNotEmpty()

        ApiKeyWithReuseSection(
            reusableCredentials = reusableCredentials,
            selectedReusableCredential = uiState.mediaProviderEditor.selectedReusableCredential,
            canUseStoredCredential = canUseStoredCredential,
            apiKey = apiKey,
            keyPresent = isKeySaved,
            onApiKeyChange = onApiKeyChange,
            onSelectReusableCredential = onSelectReusableApiCredential,
        )

        // Display Name
        EnclaveOutlinedTextField(
            value = draft.displayName,
            onValueChange = { onMediaAssetFieldChange(draft.copy(displayName = it)) },
            label = { Text("Display Name (e.g. OpenAI Images 2)") },
            modifier = Modifier.fillMaxWidth(),
        )

        // Model ID
        val canFetchModels = !uiState.mediaProviderEditor.discovery.isLoading && (apiKey.isNotBlank() || isKeySaved)
        ModelSelectionField(
            config = ApiModelConfigUi(modelId = draft.modelName),
            discovery = uiState.mediaProviderEditor.discovery,
            canFetchModels = canFetchModels,
            onConfigChange = { updatedConfig ->
                val discoveredModel =
                    uiState.mediaProviderEditor.discovery.models
                        .find { it.modelId == updatedConfig.modelId }
                val tasks = discoveredModel?.tasks ?: emptySet()
                onMediaAssetFieldChange(
                    draft.copy(
                        modelName = updatedConfig.modelId,
                        tasks = tasks,
                    ),
                )
            },
            callbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = onFetchMediaModels,
                    onUpdateSearchQuery = onUpdateModelSearchQuery,
                    onToggleProviderFilter = onToggleModelProviderFilter,
                    onClearProviderFilters = onClearModelProviderFilters,
                    onUpdateSortOption = onUpdateModelSortOption,
                ),
        )

        if (draft.provider.toDomain().showsMediaBaseUrlOverride()) {
            EnclaveOutlinedTextField(
                value = draft.baseUrl ?: "",
                onValueChange = { onMediaAssetFieldChange(draft.copy(baseUrl = it)) },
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
                            onMediaAssetFieldChange(draft.copy(tasks = newTasks))
                        },
                        enabled = !locksTaskToggles,
                    )
                }
            }
        }

        // Use as Default Toggle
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
                onCheckedChange = { onMediaAssetFieldChange(draft.copy(useAsDefault = it)) },
            )
        }

    }
}

@Preview(showBackground = true, name = "Media Configure Screen")
@Composable
fun MediaConfigureScreenPreview() {
    EnclaveTheme {
        MediaConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    mediaProviderEditor =
                        MediaProviderEditorUiState(
                            assetDraft =
                                MediaProviderAssetUi(
                                    provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENAI,
                                    capability = MediaCapabilityUi.IMAGE,
                                ),
                        ),
                ),
            apiKey = "",
            onNavigateBack = {},
            onMediaAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onFetchMediaModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
            onSaveMediaProvider = {},
        )
    }
}
