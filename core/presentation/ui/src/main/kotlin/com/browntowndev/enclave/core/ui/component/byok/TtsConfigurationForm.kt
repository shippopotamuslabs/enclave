package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveOutlinedTextFieldColors
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.TtsVoices

/**
 * Shared Settings TTS form body (extracted from TtsConfigureScreen):
 * provider picker, reusable-credential key section, display name,
 * Google/fal model discovery + selection (voices/models come from domain
 * `TtsVoices` and provider discovery — no per-host hardcoded lists),
 * optional base URL, voice picker, and use-as-default. Hosts own chrome,
 * save enablement, and persistence.
 */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsConfigurationForm(
    draft: TtsProviderAssetUi,
    discovery: ApiModelDiscoveryUiState,
    reusableCredentials: List<ReusableApiCredentialUi>,
    selectedReusableCredential: ReusableApiCredentialUi?,
    apiKey: String,
    onAssetChange: (TtsProviderAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    showUseAsDefault: Boolean = true,
) {
    var showModelSelectionSheet by remember { mutableStateOf(false) }
    val isKeySaved = selectedReusableCredential != null || draft.id.isNotEmpty()

    TtsProviderField(draft = draft, onAssetChange = onAssetChange)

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
        label = { Text("Display Name (e.g. My OpenAI TTS)") },
        modifier = Modifier.fillMaxWidth(),
    )

    TtsModelDiscoverySection(
        ttsModelDiscoverySectionArgs = TtsModelDiscoverySectionArgs(
            draft = draft,
            discovery = discovery,
            apiKey = apiKey,
            isKeySaved = isKeySaved,
            onAssetChange = onAssetChange,
            onFetchModels = discoveryCallbacks.onFetchModels,
            onOpenModelSelection = { showModelSelectionSheet = true },
        ),
    )

    TtsBaseUrlField(draft = draft, onAssetChange = onAssetChange)

    TtsVoiceField(draft = draft, onAssetChange = onAssetChange)

    TtsUseAsDefaultRow(draft = draft, showUseAsDefault = showUseAsDefault, onAssetChange = onAssetChange)

    if (showModelSelectionSheet) {
        ModelSelectionBottomSheet(
            availableModels = discovery.models,
            filteredModels = discovery.filteredModels,
            searchQuery = discovery.searchQuery,
            providerFilters = discovery.providerFilters,
            sortOption = discovery.sortOption,
            onUpdateSearchQuery = discoveryCallbacks.onUpdateSearchQuery,
            onToggleProviderFilter = discoveryCallbacks.onToggleProviderFilter,
            onClearProviderFilters = discoveryCallbacks.onClearProviderFilters,
            onUpdateSortOption = discoveryCallbacks.onUpdateSortOption,
            onModelSelected = { selectedModelId ->
                onAssetChange(draft.copy(modelName = selectedModelId))
            },
            onDismissRequest = { showModelSelectionSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TtsProviderField(
    draft: TtsProviderAssetUi,
    onAssetChange: (TtsProviderAssetUi) -> Unit,
) {
    EnclaveDropdownField(
        label = "API Provider",
        selectedOption = draft.provider.toDomain(),
        // ENC-1168: fal excluded (direct fal TTS deleted; mirrors
        // domain TtsProviderPolicy.isSupported, which composables may
        // not reference); the Provided entry is synthetic.
        options = ApiProvider.entries.filter { it.supportsMediaGeneration && it != ApiProvider.FAL },
        onOptionSelected = { provider ->
            // Provider changed: previous provider's model/voice/URL/
            // credential must not leak into the new provider;
            // null model + null baseUrl fall back to its defaults.
            onAssetChange(
                draft.copy(
                    provider = provider.toAssignmentUi(),
                    voiceName = "",
                    modelName = null,
                    baseUrl = null,
                    credentialAlias = "",
                ),
            )
        },
        optionLabel = { it.displayName },
        modifier = Modifier.padding(top = 16.dp),
    )
}

private data class TtsModelDiscoverySectionArgs(
    val draft: TtsProviderAssetUi,
    val discovery: ApiModelDiscoveryUiState,
    val apiKey: String,
    val isKeySaved: Boolean,
    val onAssetChange: (TtsProviderAssetUi) -> Unit,
    val onFetchModels: () -> Unit,
    val onOpenModelSelection: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TtsModelDiscoverySection(
    ttsModelDiscoverySectionArgs: TtsModelDiscoverySectionArgs,
) {
    if (ttsModelDiscoverySectionArgs.draft.provider.supportsTtsModelDiscovery) {
        val hasModels = ttsModelDiscoverySectionArgs.discovery.models.isNotEmpty()

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val modelHint =
                when {
                    ttsModelDiscoverySectionArgs.discovery.isLoading -> "Fetching models..."
                    hasModels -> "${ttsModelDiscoverySectionArgs.discovery.models.size} models discovered"
                    else -> "Discover models or enter a model ID manually"
                }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(if (hasModels) Modifier.clickable { ttsModelDiscoverySectionArgs.onOpenModelSelection() } else Modifier),
            ) {
                EnclaveOutlinedTextField(
                    value =
                        ttsModelDiscoverySectionArgs.draft.modelName ?: ttsModelDiscoverySectionArgs.draft.provider.ttsDefaultModelId ?: "",
                    onValueChange = { ttsModelDiscoverySectionArgs.onAssetChange(ttsModelDiscoverySectionArgs.draft.copy(modelName = it)) },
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
            Text(
                text = modelHint,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 4.dp, end = 16.dp),
            )
            DiscoveryTruncationNotice(isTruncated = ttsModelDiscoverySectionArgs.discovery.isTruncated)

            TtsDiscoverModelsButton(
                discovery = ttsModelDiscoverySectionArgs.discovery,
                hasModels = hasModels,
                canFetch = ttsModelDiscoverySectionArgs.apiKey.isNotBlank() || ttsModelDiscoverySectionArgs.isKeySaved,
                onFetchModels = ttsModelDiscoverySectionArgs.onFetchModels,
            )
        }
    }
}

@Composable
private fun ColumnScope.TtsDiscoverModelsButton(
    discovery: ApiModelDiscoveryUiState,
    hasModels: Boolean,
    canFetch: Boolean,
    onFetchModels: () -> Unit,
) {
    EnclaveTextButton(
        onClick = onFetchModels,
        enabled = !discovery.isLoading && canFetch,
        modifier = Modifier.align(Alignment.End),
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
private fun TtsBaseUrlField(
    draft: TtsProviderAssetUi,
    onAssetChange: (TtsProviderAssetUi) -> Unit,
) {
    if (draft.provider.supportsTtsCustomBaseUrl) {
        EnclaveOutlinedTextField(
            value = draft.baseUrl ?: "",
            onValueChange = { onAssetChange(draft.copy(baseUrl = it)) },
            label = { Text("Base URL (Optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TtsVoiceField(
    draft: TtsProviderAssetUi,
    onAssetChange: (TtsProviderAssetUi) -> Unit,
) {
    val voices = TtsVoices.getVoicesForProvider(draft.provider.toDomain())
    EnclaveDropdownField(
        label = "Voice",
        selectedOption = voices.find { it.id == draft.voiceName },
        placeholder = "Select a voice",
        options = voices,
        onOptionSelected = { voice ->
            onAssetChange(draft.copy(voiceName = voice.id))
        },
        optionLabel = { it.displayName },
    )
}

@Composable
private fun TtsUseAsDefaultRow(
    draft: TtsProviderAssetUi,
    showUseAsDefault: Boolean,
    onAssetChange: (TtsProviderAssetUi) -> Unit,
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
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Set this as the default voice model for synthesized responses.",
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
