package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiKeyWithReuseSection
import com.browntowndev.enclave.core.ui.component.byok.ModelSelectionBottomSheet
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveOutlinedTextFieldColors
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("CyclomaticComplexMethod")
@Composable
fun LiveVoiceConfigureScreen(
    uiState: SettingsUiState,
    apiKey: String,
    onNavigateBack: () -> Unit,
    onLiveVoiceAssetFieldChange: (LiveVoiceProviderAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    onSaveLiveVoiceProvider: () -> Unit,
    onFetchLiveVoiceModels: () -> Unit,
    onUpdateModelSearchQuery: (String) -> Unit,
    onToggleModelProviderFilter: (String) -> Unit,
    onClearModelProviderFilters: () -> Unit,
    onUpdateModelSortOption: (ModelSortOption) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val draft = uiState.liveVoiceProviderEditor.assetDraft ?: LiveVoiceProviderAssetUi()
    val isKeySaved = uiState.liveVoiceProviderEditor.selectedReusableCredential != null || draft.id.isNotEmpty()
    var showModelSelectionSheet by remember { mutableStateOf(false) }

    val isSaveEnabled = liveVoiceSaveEnabled(draft, apiKey, isKeySaved)

    EnclaveProviderConfigureScaffold(
        title = "Live Voice Provider",
        saveText = "Save Live Voice Provider",
        saveEnabled = isSaveEnabled,
        onNavigateBack = onNavigateBack,
        onSave = onSaveLiveVoiceProvider,
        snackbarHostState = snackbarHostState,
    ) {
        ProviderDropdownSection(draft, onLiveVoiceAssetFieldChange)

        LiveVoiceApiKeySection(
            uiState = uiState,
            draft = draft,
            apiKey = apiKey,
            isKeySaved = isKeySaved,
            onApiKeyChange = onApiKeyChange,
            onSelectReusableApiCredential = onSelectReusableApiCredential,
        )

        EnclaveOutlinedTextField(
            value = draft.displayName,
            onValueChange = { onLiveVoiceAssetFieldChange(draft.copy(displayName = it)) },
            label = { Text("Display Name (e.g. My OpenAI Live Voice)") },
            modifier = Modifier.fillMaxWidth(),
        )

        ModelDiscoverySection(
            draft = draft,
            discovery = uiState.liveVoiceProviderEditor.discovery,
            apiKey = apiKey,
            isKeySaved = isKeySaved,
            onLiveVoiceAssetFieldChange = onLiveVoiceAssetFieldChange,
            onFetchLiveVoiceModels = onFetchLiveVoiceModels,
            onShowModelSelectionSheet = { showModelSelectionSheet = true },
        )

        CustomBaseUrlFieldIfSupported(draft, onLiveVoiceAssetFieldChange)

        VoiceDropdownSection(draft, onLiveVoiceAssetFieldChange)

        EnclaveToggleRow(
            title = "Use as Default",
            subtitle = "Set this as the default Live Voice provider for realtime conversations.",
            checked = draft.useAsDefault,
            onCheckedChange = { onLiveVoiceAssetFieldChange(draft.copy(useAsDefault = it)) },
            modifier = Modifier.padding(top = 8.dp),
        )

    }

    ModelSelectionSheetIfVisible(
        show = showModelSelectionSheet,
        uiState = uiState,
        draft = draft,
        onLiveVoiceAssetFieldChange = onLiveVoiceAssetFieldChange,
        onUpdateModelSearchQuery = onUpdateModelSearchQuery,
        onToggleModelProviderFilter = onToggleModelProviderFilter,
        onClearModelProviderFilters = onClearModelProviderFilters,
        onUpdateModelSortOption = onUpdateModelSortOption,
        onDismiss = { showModelSelectionSheet = false },
    )
}

private fun liveVoiceSaveEnabled(
    draft: LiveVoiceProviderAssetUi,
    apiKey: String,
    isKeySaved: Boolean,
): Boolean {
    val hasCredential = apiKey.isNotBlank() || isKeySaved
    return draft.displayName.isNotBlank() && draft.voiceName.isNotBlank() && hasCredential
}

private fun modelHintFor(
    discovery: com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState,
    hasModels: Boolean,
): String =
    when {
        discovery.isLoading -> "Fetching models..."
        hasModels -> "${discovery.models.size} models discovered"
        else -> "Discover models or enter a model ID manually"
    }

@Composable
private fun ProviderDropdownSection(
    draft: LiveVoiceProviderAssetUi,
    onLiveVoiceAssetFieldChange: (LiveVoiceProviderAssetUi) -> Unit,
) {
    EnclaveDropdownField(
        label = "API Provider",
        selectedOption = draft.provider,
        options = ApiProviderUi.entries.filter { it.supportsRealtimeVoice },
        onOptionSelected = { provider ->
            onLiveVoiceAssetFieldChange(draft.copy(provider = provider, voiceName = ""))
        },
        optionLabel = { it.displayName },
        modifier = Modifier.padding(top = 16.dp),
    )
}

@Composable
private fun LiveVoiceApiKeySection(
    uiState: SettingsUiState,
    draft: LiveVoiceProviderAssetUi,
    apiKey: String,
    isKeySaved: Boolean,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
) {
    val reusableCredentials =
        reusableCredentialsForProvider(
            provider = draft.provider,
            apiAssets = uiState.apiProvidersSheet.assets,
            mediaAssets = uiState.mediaProvidersSheet.assets,
            ttsAssets = uiState.ttsProvidersSheet.assets,
            liveVoiceAssets = uiState.liveVoiceProvidersSheet.assets,
            excludeLiveVoiceProviderId = draft.id.takeIf { it.isNotEmpty() },
        )
    val canUseStoredCredential = draft.id.isEmpty() && reusableCredentials.isNotEmpty()

    ApiKeyWithReuseSection(
        reusableCredentials = reusableCredentials,
        selectedReusableCredential = uiState.liveVoiceProviderEditor.selectedReusableCredential,
        canUseStoredCredential = canUseStoredCredential,
        apiKey = apiKey,
        keyPresent = isKeySaved,
        onApiKeyChange = onApiKeyChange,
        onSelectReusableCredential = onSelectReusableApiCredential,
    )
}

@Composable
private fun ModelDiscoverySection(
    draft: LiveVoiceProviderAssetUi,
    discovery: com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState,
    apiKey: String,
    isKeySaved: Boolean,
    onLiveVoiceAssetFieldChange: (LiveVoiceProviderAssetUi) -> Unit,
    onFetchLiveVoiceModels: () -> Unit,
    onShowModelSelectionSheet: () -> Unit,
) {
    val hasModels = discovery.models.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LiveVoiceModelField(
            draft = draft,
            hasModels = hasModels,
            onLiveVoiceAssetFieldChange = onLiveVoiceAssetFieldChange,
            onShowModelSelectionSheet = onShowModelSelectionSheet,
        )
        Text(
            text = modelHintFor(discovery, hasModels),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 4.dp, end = 16.dp),
        )
        if (discovery.isTruncated) {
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

        LiveVoiceFetchButton(
            discovery = discovery,
            hasModels = hasModels,
            apiKey = apiKey,
            isKeySaved = isKeySaved,
            onFetchLiveVoiceModels = onFetchLiveVoiceModels,
            modifier = Modifier.align(Alignment.End),
        )
    }
}

@Composable
private fun LiveVoiceModelField(
    draft: LiveVoiceProviderAssetUi,
    hasModels: Boolean,
    onLiveVoiceAssetFieldChange: (LiveVoiceProviderAssetUi) -> Unit,
    onShowModelSelectionSheet: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (hasModels) Modifier.clickable { onShowModelSelectionSheet() } else Modifier),
    ) {
        EnclaveOutlinedTextField(
            value = draft.modelName ?: draft.provider.liveVoiceDefaultModelId.orEmpty(),
            onValueChange = { onLiveVoiceAssetFieldChange(draft.copy(modelName = it)) },
            readOnly = hasModels,
            enabled = !hasModels,
            label = { Text("Model ID") },
            trailingIcon =
                if (hasModels) {
                    {
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Select model",
                            tint = EnclaveThemeAccessor.colors.textMuted,
                        )
                    }
                } else {
                    null
                },
            modifier = Modifier.fillMaxWidth(),
            colors = enclaveOutlinedTextFieldColors(),
        )
    }
}

@Composable
private fun LiveVoiceFetchButton(
    discovery: com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState,
    hasModels: Boolean,
    apiKey: String,
    isKeySaved: Boolean,
    onFetchLiveVoiceModels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canFetch = !discovery.isLoading && (apiKey.isNotBlank() || isKeySaved)
    EnclaveTextButton(
        onClick = onFetchLiveVoiceModels,
        enabled = canFetch,
        modifier = modifier,
    ) {
        if (discovery.isLoading) {
            EnclaveCircularProgressIndicator(modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Loading models\u2026")
        } else {
            Icon(
                imageVector = if (hasModels) Icons.Default.Refresh else Icons.Default.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (hasModels) "Refresh Models" else "Discover Models")
        }
    }
}

@Composable
private fun CustomBaseUrlFieldIfSupported(
    draft: LiveVoiceProviderAssetUi,
    onLiveVoiceAssetFieldChange: (LiveVoiceProviderAssetUi) -> Unit,
) {
    if (draft.provider.supportsLiveVoiceCustomBaseUrl) {
        EnclaveOutlinedTextField(
            value = draft.baseUrl ?: "",
            onValueChange = { onLiveVoiceAssetFieldChange(draft.copy(baseUrl = it)) },
            label = { Text("Base URL (Optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun VoiceDropdownSection(
    draft: LiveVoiceProviderAssetUi,
    onLiveVoiceAssetFieldChange: (LiveVoiceProviderAssetUi) -> Unit,
) {
    val voices = draft.provider.liveVoiceVoices
    EnclaveDropdownField(
        label = "Voice",
        selectedOption = voices.find { it.id == draft.voiceName },
        placeholder = "Select a voice",
        options = voices,
        onOptionSelected = { voice ->
            onLiveVoiceAssetFieldChange(draft.copy(voiceName = voice.id))
        },
        optionLabel = { it.displayName },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSelectionSheetIfVisible(
    show: Boolean,
    uiState: SettingsUiState,
    draft: LiveVoiceProviderAssetUi,
    onLiveVoiceAssetFieldChange: (LiveVoiceProviderAssetUi) -> Unit,
    onUpdateModelSearchQuery: (String) -> Unit,
    onToggleModelProviderFilter: (String) -> Unit,
    onClearModelProviderFilters: () -> Unit,
    onUpdateModelSortOption: (ModelSortOption) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!show) return
    val discovery = uiState.liveVoiceProviderEditor.discovery
    ModelSelectionBottomSheet(
        availableModels = discovery.models,
        filteredModels = discovery.filteredModels,
        searchQuery = discovery.searchQuery,
        providerFilters = discovery.providerFilters,
        sortOption = discovery.sortOption,
        onUpdateSearchQuery = onUpdateModelSearchQuery,
        onToggleProviderFilter = onToggleModelProviderFilter,
        onClearProviderFilters = onClearModelProviderFilters,
        onUpdateSortOption = onUpdateModelSortOption,
        onModelSelected = { selectedModelId ->
            onLiveVoiceAssetFieldChange(draft.copy(modelName = selectedModelId))
        },
        onDismissRequest = onDismiss,
    )
}

@Preview(showBackground = true, name = "Live Voice Configure Screen")
@Composable
fun LiveVoiceConfigureScreenPreview() {
    EnclaveTheme {
        LiveVoiceConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    liveVoiceProviderEditor =
                        LiveVoiceProviderEditorUiState(
                            assetDraft =
                                LiveVoiceProviderAssetUi(
                                    displayName = "My OpenAI Live Voice",
                                    provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENAI,
                                    voiceName = "alloy",
                                    modelName = ApiProviderUi.OPENAI.liveVoiceDefaultModelId,
                                ),
                        ),
                ),
            apiKey = "test-key",
            onNavigateBack = {},
            onLiveVoiceAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onSaveLiveVoiceProvider = {},
            onFetchLiveVoiceModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
        )
    }
}
