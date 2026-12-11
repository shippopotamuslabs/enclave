package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.component.enclave.enclaveOutlinedTextFieldColors
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.TtsVoices

private const val DEFAULT_GOOGLE_TTS_MODEL_ID = "gemini-3.1-flash-tts-preview"
private const val DEFAULT_FAL_TTS_MODEL_ID = "fal-ai/minimax/speech-02-hd"

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("CyclomaticComplexMethod")
@Composable
fun TtsConfigureScreen(
    uiState: SettingsUiState,
    apiKey: String,
    onNavigateBack: () -> Unit,
    onTtsAssetFieldChange: (TtsProviderAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableApiCredential: (String?) -> Unit,
    onSaveTtsProvider: () -> Unit,
    onFetchApiModels: () -> Unit,
    onUpdateModelSearchQuery: (String) -> Unit,
    onToggleModelProviderFilter: (String) -> Unit,
    onClearModelProviderFilters: () -> Unit,
    onUpdateModelSortOption: (ModelSortOption) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val draft = uiState.ttsProviderEditor.assetDraft ?: TtsProviderAssetUi()
    val isKeySaved = uiState.ttsProviderEditor.selectedReusableCredential != null || draft.id.isNotEmpty()
    var providerDropdownExpanded by remember { mutableStateOf(false) }
    var voiceDropdownExpanded by remember { mutableStateOf(false) }
    var showModelSelectionSheet by remember { mutableStateOf(false) }

    val isSaveEnabled =
        draft.displayName.isNotBlank() &&
            draft.voiceName.isNotBlank() &&
            (apiKey.isNotBlank() || isKeySaved)

    // Glass-host detail route (ENC-433, ENC-431/432 seam): with an
    // EnclaveGlassHost above and the Tonal family, the content column is
    // the haze source and the back header glazes over the form scrolling
    // beneath it; without a host or under Neo the header renders solid
    // in-flow (chrome.top = 0 there). The scaffold owns the horizontal
    // screen padding, replacing the old content inset.
    EnclaveTabScaffold(
        snackbarHostState = snackbarHostState,
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = {
            EnclaveBackScreenHeader(
                title = "TTS Provider",
                onBackClick = onNavigateBack,
            )
        },
        bottomBar = {
            EnclavePrimaryButton(
                text = "Save TTS Provider",
                onClick = onSaveTtsProvider,
                enabled = isSaveEnabled,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                        .padding(bottom = 20.dp),
            )
        },
    ) { chrome ->
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(top = chrome.top),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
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
                                onTtsAssetFieldChange(draft.copy(provider = provider.toAssignmentUi(), voiceName = ""))
                                providerDropdownExpanded = false
                            },
                        )
                    }
                }
            }

            val reusableCredentials =
                reusableCredentialsForProvider(
                    provider = draft.provider.toDomain(),
                    apiAssets = uiState.apiProvidersSheet.assets,
                    mediaAssets = uiState.mediaProvidersSheet.assets,
                    ttsAssets = uiState.ttsProvidersSheet.assets,
                    excludeTtsProviderId = draft.id.takeIf { it.isNotEmpty() }?.let { TtsProviderId(it) },
                )
            val canUseStoredCredential = draft.id.isEmpty() && reusableCredentials.isNotEmpty()

            ApiKeyWithReuseSection(
                reusableCredentials = reusableCredentials,
                selectedReusableCredential = uiState.ttsProviderEditor.selectedReusableCredential,
                canUseStoredCredential = canUseStoredCredential,
                apiKey = apiKey,
                keyPresent = isKeySaved,
                onApiKeyChange = onApiKeyChange,
                onSelectReusableCredential = onSelectReusableApiCredential,
            )

            // Display Name
            EnclaveOutlinedTextField(
                value = draft.displayName,
                onValueChange = { onTtsAssetFieldChange(draft.copy(displayName = it)) },
                label = { Text("Display Name (e.g. My OpenAI TTS)") },
                modifier = Modifier.fillMaxWidth(),
            )

            if (draft.provider.toDomain() == ApiProvider.GOOGLE || draft.provider.toDomain() == ApiProvider.FAL) {
                val discovery = uiState.ttsProviderEditor.discovery
                val hasModels = discovery.models.isNotEmpty()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val modelHint =
                        when {
                            discovery.isLoading -> "Fetching models..."
                            hasModels -> "${discovery.models.size} models discovered"
                            else -> "Discover models or enter a model ID manually"
                        }
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(if (hasModels) Modifier.clickable { showModelSelectionSheet = true } else Modifier),
                    ) {
                        EnclaveOutlinedTextField(
                            value = draft.modelName ?: draft.provider.toDomain().defaultTtsModelId(),
                            onValueChange = { onTtsAssetFieldChange(draft.copy(modelName = it)) },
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

                    EnclaveTextButton(
                        onClick = onFetchApiModels,
                        enabled = !uiState.ttsProviderEditor.discovery.isLoading && (apiKey.isNotBlank() || isKeySaved),
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        if (uiState.ttsProviderEditor.discovery.isLoading) {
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
            }

            // Base URL (for proxies)
            if (draft.provider.toDomain() == ApiProvider.OPENAI || draft.provider.toDomain() == ApiProvider.FAL) {
                EnclaveOutlinedTextField(
                    value = draft.baseUrl ?: "",
                    onValueChange = { onTtsAssetFieldChange(draft.copy(baseUrl = it)) },
                    label = { Text("Base URL (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Voice Selection
            val voices = TtsVoices.getVoicesForProvider(draft.provider.toDomain())
            ExposedDropdownMenuBox(
                expanded = voiceDropdownExpanded,
                onExpandedChange = { voiceDropdownExpanded = it },
                modifier = Modifier.fillMaxWidth(),
            ) {
                EnclaveOutlinedTextField(
                    value = voices.find { it.id == draft.voiceName }?.displayName ?: "Select a voice",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Voice") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceDropdownExpanded) },
                    modifier =
                        Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded = voiceDropdownExpanded,
                    onDismissRequest = { voiceDropdownExpanded = false },
                    modifier = Modifier.enclaveMenuSurface(),
                ) {
                    voices.forEach { voice ->
                        DropdownMenuItem(
                            text = { Text(voice.displayName) },
                            onClick = {
                                onTtsAssetFieldChange(draft.copy(voiceName = voice.id))
                                voiceDropdownExpanded = false
                            },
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
                    onCheckedChange = { onTtsAssetFieldChange(draft.copy(useAsDefault = it)) },
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    if (showModelSelectionSheet) {
        val discovery = uiState.ttsProviderEditor.discovery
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
                onTtsAssetFieldChange(draft.copy(modelName = selectedModelId))
            },
            onDismissRequest = { showModelSelectionSheet = false },
        )
    }
}

private fun ApiProvider.defaultTtsModelId(): String =
    when (this) {
        ApiProvider.FAL -> DEFAULT_FAL_TTS_MODEL_ID
        else -> DEFAULT_GOOGLE_TTS_MODEL_ID
    }

// ==================== PREVIEWS ====================

@Preview(showBackground = true, name = "TTS Configure Screen")
@Composable
fun TtsConfigureScreenPreview() {
    EnclaveTheme {
        TtsConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    ttsProviderEditor =
                        TtsProviderEditorUiState(
                            assetDraft =
                                TtsProviderAssetUi(
                                    displayName = "My Google TTS",
                                    provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.GOOGLE,
                                    voiceName = "Puck",
                                    modelName = "gemini-3.1-flash-tts-preview",
                                ),
                        ),
                ),
            apiKey = "test-key",
            onNavigateBack = {},
            onTtsAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onSaveTtsProvider = {},
            onFetchApiModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
        )
    }
}
