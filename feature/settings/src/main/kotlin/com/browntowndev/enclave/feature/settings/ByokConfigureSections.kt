package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.byok.CredentialsConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterProvidersBottomSheet
import com.browntowndev.enclave.core.ui.component.byok.PresetConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId

internal data class ByokPresetSectionArgs(
    val uiState: SettingsUiState,
    val draftAsset: ApiModelAssetUi,
    val selectedConfig: ApiModelConfigUi,
    val apiKey: String,
    val onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    val onNavigateToCustomHeaders: () -> Unit,
    val onFetchApiModels: () -> Unit,
    val onUpdateModelSearchQuery: (String) -> Unit,
    val onToggleModelProviderFilter: (String) -> Unit,
    val onClearModelProviderFilters: () -> Unit,
    val onUpdateModelSortOption: (ModelSortOption) -> Unit,
    val onShowOpenRouterProvidersSheet: (modelId: String) -> Unit,
)

internal data class ByokCredentialsSectionArgs(
    val uiState: SettingsUiState,
    val draftAsset: ApiModelAssetUi,
    val onApiModelAssetFieldChange: (ApiModelAssetUi) -> Unit,
    val onApiKeyChange: (String) -> Unit,
    val onSelectReusableApiCredential: (String?) -> Unit,
    val onTestApiProviderConnection: () -> Unit,
    val onDeleteVaultCredential: (VaultDeleteRequest) -> Unit,
)

private fun canFetchModelsFor(
    uiState: SettingsUiState,
    apiKey: String,
    draftAsset: ApiModelAssetUi,
): Boolean {
    val hasStoredCredential =
        apiKey.isNotBlank() ||
            draftAsset.credentialsId.isNotEmpty() ||
            uiState.apiProviderEditor.selectedReusableCredential != null
    return !uiState.apiProviderEditor.discovery.isLoading && hasStoredCredential
}

private fun openRouterRequestFor(
    uiState: SettingsUiState,
    draftAsset: ApiModelAssetUi,
    selectedConfig: ApiModelConfigUi,
): Triple<String, String?, String?>? {
    if (selectedConfig.modelId.isBlank()) return null
    val credentialAlias =
        uiState.apiProviderEditor.selectedReusableCredential?.credentialAlias
            ?: draftAsset.credentialAlias.takeIf { it.isNotBlank() }
    return Triple(selectedConfig.modelId, credentialAlias, draftAsset.baseUrl)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ByokPresetSection(byokPresetSectionArgs: ByokPresetSectionArgs) {
    PresetConfigurationForm(
        provider = byokPresetSectionArgs.draftAsset.provider,
        parameterSupport = byokPresetSectionArgs.uiState.apiProviderEditor.parameterSupport,
        config = byokPresetSectionArgs.selectedConfig,
        selectedModelMetadata =
            byokPresetSectionArgs.uiState.apiProviderEditor.discovery.models.find {
                it.modelId == byokPresetSectionArgs.selectedConfig.modelId
            },
        discovery = byokPresetSectionArgs.uiState.apiProviderEditor.discovery,
        canFetchModels = canFetchModelsFor(byokPresetSectionArgs.uiState, byokPresetSectionArgs.apiKey, byokPresetSectionArgs.draftAsset),
        onConfigChange = byokPresetSectionArgs.onApiModelConfigFieldChange,
        onNavigateToCustomHeaders = byokPresetSectionArgs.onNavigateToCustomHeaders,
        discoveryCallbacks =
            ModelDiscoveryFieldCallbacks(
                onFetchModels = byokPresetSectionArgs.onFetchApiModels,
                onUpdateSearchQuery = byokPresetSectionArgs.onUpdateModelSearchQuery,
                onToggleProviderFilter = byokPresetSectionArgs.onToggleModelProviderFilter,
                onClearProviderFilters = byokPresetSectionArgs.onClearModelProviderFilters,
                onUpdateSortOption = byokPresetSectionArgs.onUpdateModelSortOption,
            ),
        onShowOpenRouterProvidersSheet = {
            openRouterRequestFor(
                byokPresetSectionArgs.uiState,
                byokPresetSectionArgs.draftAsset,
                byokPresetSectionArgs.selectedConfig,
            )?.let { request ->
                byokPresetSectionArgs.onShowOpenRouterProvidersSheet(request.first)
            }
        },
    )
}

private fun savedAssetForDraft(byokCredentialsSectionArgs: ByokCredentialsSectionArgs): ApiModelAssetUi? =
    byokCredentialsSectionArgs.uiState.apiProvidersSheet.assets.firstOrNull {
        it.credentialsId == byokCredentialsSectionArgs.draftAsset.credentialsId && it.credentialsId.isNotEmpty()
    } ?: byokCredentialsSectionArgs.uiState.apiProvidersSheet.selectedAsset?.takeIf {
        it.credentialsId == byokCredentialsSectionArgs.draftAsset.credentialsId && it.credentialsId.isNotEmpty()
    }

private fun testConnectionHintFor(
    byokCredentialsSectionArgs: ByokCredentialsSectionArgs,
    savedAsset: ApiModelAssetUi?,
): String? =
    if (
        vaultedDraftDiffersFromSaved(
            draftAsset = byokCredentialsSectionArgs.draftAsset,
            savedAsset = savedAsset,
            apiKey = byokCredentialsSectionArgs.uiState.currentApiKey,
            credentialAlias =
                byokCredentialsSectionArgs.uiState.apiProviderEditor.selectedReusableCredential?.credentialAlias
                    ?: byokCredentialsSectionArgs.draftAsset.credentialAlias,
        )
    ) {
        BYOK_VAULT_TEST_SAVE_HINT
    } else {
        null
    }

@Composable
internal fun ByokCredentialsSection(byokCredentialsSectionArgs: ByokCredentialsSectionArgs) {
    val draftVaultValues = byokCredentialsSectionArgs.draftAsset.draftVaultValues()
    val testConnectionHint = testConnectionHintFor(byokCredentialsSectionArgs, savedAssetForDraft(byokCredentialsSectionArgs))
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CredentialsConfigurationForm(
            asset = byokCredentialsSectionArgs.draftAsset,
            reusableCredentials =
                reusableCredentialsForProvider(
                    provider = byokCredentialsSectionArgs.draftAsset.provider,
                    apiAssets = byokCredentialsSectionArgs.uiState.apiProvidersSheet.assets,
                    mediaAssets = byokCredentialsSectionArgs.uiState.mediaProvidersSheet.assets,
                    ttsAssets = byokCredentialsSectionArgs.uiState.ttsProvidersSheet.assets,
                    excludeApiCredentialsId = byokCredentialsSectionArgs.draftAsset.credentialsId.takeIf { it.isNotEmpty() },
                ),
            selectedReusableCredential = byokCredentialsSectionArgs.uiState.apiProviderEditor.selectedReusableCredential,
            apiKey = byokCredentialsSectionArgs.uiState.currentApiKey,
            connectionTestStatus = byokCredentialsSectionArgs.uiState.apiProviderEditor.connectionTestStatus,
            onAssetChange = byokCredentialsSectionArgs.onApiModelAssetFieldChange,
            onApiKeyChange = byokCredentialsSectionArgs.onApiKeyChange,
            onSelectReusableCredential = byokCredentialsSectionArgs.onSelectReusableApiCredential,
            onTestConnection = byokCredentialsSectionArgs.onTestApiProviderConnection,
            baseUrlEnabled =
                byokCredentialsSectionArgs.draftAsset.provider.supportsByokCustomBaseUrl ||
                    !byokCredentialsSectionArgs.uiState.apiProviderEditor.vaultEnrollmentApplies,
            testConnectionHint = testConnectionHint,
        )
        byokCredentialsSectionArgs.uiState.apiProviderEditor.vaultSaveError?.let { message ->
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.error,
            )
        }
        draftVaultValues.existingVaultCredentialId?.let { vaultCredentialId ->
            VaultCredentialDeleteSection(byokCredentialsSectionArgs, vaultCredentialId)
        }
    }
}

@Composable
private fun VaultCredentialDeleteSection(
    byokCredentialsSectionArgs: ByokCredentialsSectionArgs,
    vaultCredentialId: String,
) {
    Text(
        text = BYOK_VAULT_STORED_NOTE,
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
    EnclaveTextButton(
        text = BYOK_VAULT_DELETE_LABEL,
        onClick = {
            byokCredentialsSectionArgs.onDeleteVaultCredential(
                VaultDeleteRequest(
                    credentialsId = ApiCredentialsId(byokCredentialsSectionArgs.draftAsset.credentialsId),
                    vaultCredentialId = vaultCredentialId,
                    provider =
                        resolveVaultDeleteProvider(
                            candidates =
                                byokCredentialsSectionArgs.uiState.apiProvidersSheet.assets +
                                    listOf(byokCredentialsSectionArgs.draftAsset),
                            credentialsId = byokCredentialsSectionArgs.draftAsset.credentialsId,
                            vaultCredentialId = vaultCredentialId,
                        ),
                ),
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OpenRouterSheetSection(
    uiState: SettingsUiState,
    selectedConfig: ApiModelConfigUi?,
    onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    onDismissOpenRouterProvidersSheet: () -> Unit,
) {
    if (!uiState.apiProviderEditor.isOpenRouterProvidersSheetOpen || selectedConfig == null) return
    OpenRouterProvidersBottomSheet(
        openRouterEndpointsState = uiState.apiProviderEditor.openRouterEndpointsState,
        selectedPreferredProvider = selectedConfig.openRouterRouting.preferredProvider,
        onSelectPreferredProvider = { providerSlug ->
            onApiModelConfigFieldChange(
                selectedConfig.copy(
                    openRouterRouting = updatedRouting(selectedConfig, providerSlug),
                ),
            )
        },
        onDismissRequest = onDismissOpenRouterProvidersSheet,
    )
}

private fun updatedRouting(
    selectedConfig: ApiModelConfigUi,
    providerSlug: String?,
): com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi =
    if (providerSlug.isNullOrBlank()) {
        selectedConfig.openRouterRouting.copy(
            preferredProvider = null,
            allowFallbacks = true,
        )
    } else {
        selectedConfig.openRouterRouting.copy(
            preferredProvider = providerSlug,
            allowFallbacks = false,
        )
    }
