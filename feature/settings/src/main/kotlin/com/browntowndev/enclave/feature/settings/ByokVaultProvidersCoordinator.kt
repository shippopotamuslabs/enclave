package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class SaveVaultedCredentialsNowArgs(
    val apiState: MutableStateFlow<ApiProvidersTransientState>,
    val currentApiKey: MutableStateFlow<String>,
    val assetDraft: ApiModelAssetUi,
    val provider: ApiProvider,
    val existingCredentialsId: String?,
    val onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
    val onShowSnackbar: (String) -> Unit,
)

/**
 * Outcome of the vault-save gate (ENC-1165 review F10): the enroll
 * predicate and its blocked-save reasons are computed once, where the
 * predicate lives, instead of the parent re-deriving them.
 */
internal sealed interface VaultedCredentialSaveOutcome {
    /** The vault enroll branch owns this save. */
    data object Handled : VaultedCredentialSaveOutcome

    /** Blank key: no enrollment applies; the parent handles the save. */
    data object NotApplicable : VaultedCredentialSaveOutcome

    /** Typed key that cannot enroll; [message] is the snackbar copy. */
    data class Blocked(
        val message: String,
    ) : VaultedCredentialSaveOutcome
}

// ByokProvidersCoordinator is the composition root that constructs this
// sub-coordinator manually, so it declares no @Inject constructor.
internal class ByokVaultProvidersCoordinator(
    private val apiProviderUseCases: SettingsApiProviderUseCases,
    private val apiModelAssetUiMapper: ApiModelAssetUiMapper,
    private val loggingPort: LoggingPort,
    private val enrollByokVaultCredentialUseCase: EnrollByokVaultCredentialUseCase,
    private val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
) {
    /**
     * Server vault delete run inside the deletion execute step (after
     * reassignment/local deletion succeeds), so a blocked or pending
     * deletion never touches the server credential. Returns false (and
     * surfaces the vault copy) on failure.
     */
    suspend fun deleteVaultCredential(
        vaultCredentialId: String,
        onShowSnackbar: (String) -> Unit,
    ): Boolean {
        // F4: another row may still share this vault marker (blank-key
        // saves share it); the server credential must survive for it.
        val stillReferenced =
            apiProviderUseCases
                .getApiModelAssets()
                .first()
                .any { it.credentials.byokVaultCredentialId == vaultCredentialId }
        if (stillReferenced) return true
        return try {
            deleteByokVaultCredentialUseCase(vaultCredentialId)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loggingPort.error(TAG, "Failed to delete BYOK vault credential", e)
            onShowSnackbar(byokVaultErrorMessage(e, ByokVaultOperation.DELETE))
            false
        }
    }

    /**
     * Vault-save gate (ENC-1165): a typed key enrolls when signed in,
     * the provider supports proxy chat, and the asset is new or
     * already vaulted; a typed key that cannot enroll is
     * [VaultedCredentialSaveOutcome.Blocked] with the snackbar copy
     * computed here; a blank key is
     * [VaultedCredentialSaveOutcome.NotApplicable] and the caller
     * handles the blank-key edit / vault-marker sharing salvage.
     */
    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun onSaveVaultedCredentialsIfWanted(
        scope: CoroutineScope,
        apiState: MutableStateFlow<ApiProvidersTransientState>,
        currentApiKey: MutableStateFlow<String>,
        assetDraft: ApiModelAssetUi,
        isSignedIn: Boolean,
        onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
        onShowSnackbar: (String) -> Unit,
    ): VaultedCredentialSaveOutcome {
        if (currentApiKey.value.isBlank()) {
            return VaultedCredentialSaveOutcome.NotApplicable
        }
        val provider = assetDraft.provider.toDomain()
        val existingCredentialsId = assetDraft.credentialsId.takeIf { it.isNotEmpty() }
        val wanted =
            isSignedIn &&
                provider.supportsByokVaultProxyChat &&
                (existingCredentialsId == null || assetDraft.byokVaultCredentialId != null)
        if (!wanted) {
            return VaultedCredentialSaveOutcome.Blocked(
                when {
                    !isSignedIn ->
                        "Sign in to store your provider key in your vault."
                    !provider.supportsByokVaultProxyChat ->
                        "${provider.displayName} cloud chat is not available through Enclave functions yet."
                    existingCredentialsId != null && assetDraft.byokVaultCredentialId == null ->
                        "Delete this credential and re-add it to store the key in your vault."
                    else ->
                        "Keys stored on this device can no longer be used. Store the key in your vault instead."
                },
            )
        }
        onSaveVaultedCredentials(
            scope = scope,
            apiState = apiState,
            currentApiKey = currentApiKey,
            assetDraft = assetDraft,
            provider = provider,
            existingCredentialsId = existingCredentialsId,
            onSuccess = onSuccess,
            onShowSnackbar = onShowSnackbar,
        )
        return VaultedCredentialSaveOutcome.Handled
    }

    /**
     * Vault save (ENC-1159): the plaintext key goes only to the enroll
     * call; the local row is the enroll use case's blank-key save with
     * the `vaulted:<id>` marker and a null encrypted key. On enroll
     * failure nothing is saved locally and the sheet shows the error.
     * Re-enrolling an already-vaulted asset updates its row in place,
     * then removes the old server credential best-effort.
     */
    @Suppress("LongParameterList")
    fun onSaveVaultedCredentials(
        scope: CoroutineScope,
        apiState: MutableStateFlow<ApiProvidersTransientState>,
        currentApiKey: MutableStateFlow<String>,
        assetDraft: ApiModelAssetUi,
        provider: ApiProvider,
        existingCredentialsId: String?,
        onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
        onShowSnackbar: (String) -> Unit,
    ) {
        scope.launch {
            try {
                saveVaultedCredentialsNow(
                    saveVaultedCredentialsNowArgs =
                        SaveVaultedCredentialsNowArgs(
                            apiState = apiState,
                            currentApiKey = currentApiKey,
                            assetDraft = assetDraft,
                            provider = provider,
                            existingCredentialsId = existingCredentialsId,
                            onSuccess = onSuccess,
                            onShowSnackbar = onShowSnackbar,
                        ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.error(TAG, "Failed to store BYOK credential in vault", e)
                apiState.update { it.copy(vaultSaveError = byokVaultErrorMessage(e, ByokVaultOperation.STORE)) }
            }
        }
    }

    private suspend fun saveVaultedCredentialsNow(saveVaultedCredentialsNowArgs: SaveVaultedCredentialsNowArgs) {
        // The vault proxy drives the provider's canonical
        // endpoint only, so a custom base URL is never
        // forwarded (null enrolls the canonical base) — and
        // custom headers are not forwarded by the proxy either.
        val metadata =
            enrollByokVaultCredentialUseCase(
                provider = saveVaultedCredentialsNowArgs.provider,
                label = saveVaultedCredentialsNowArgs.assetDraft.displayName,
                apiKey = saveVaultedCredentialsNowArgs.currentApiKey.value,
                existingCredentialsId = saveVaultedCredentialsNowArgs.existingCredentialsId?.let(::ApiCredentialsId),
                baseUrl = null,
            )
        val oldVaultRemovalFailed =
            removePreviousVaultCredential(saveVaultedCredentialsNowArgs.assetDraft.byokVaultCredentialId, metadata.id)
        val assets = apiProviderUseCases.getApiModelAssets().first()
        val persistedAsset = findPersistedVaultAsset(assets, metadata.id, saveVaultedCredentialsNowArgs.existingCredentialsId)
        val ensured =
            ensureDefaultPreset(saveVaultedCredentialsNowArgs.provider, persistedAsset, saveVaultedCredentialsNowArgs.existingCredentialsId)
        val updatedAsset = apiModelAssetUiMapper.map(ensured.asset)
        saveVaultedCredentialsNowArgs.currentApiKey.value = ""
        saveVaultedCredentialsNowArgs.apiState.update { state ->
            state.copy(
                selectedAsset = updatedAsset,
                assetDraft = updatedAsset,
                presetDraft = ensured.createdPreset ?: state.presetDraft,
                selectedReusableApiCredentialAlias = null,
                selectedReusableApiCredentialName = null,
                discoveredApiModelScope = updatedAsset.toDiscoveryScope(),
                connectionTestStatus = ApiConnectionTestStatus.IDLE,
                connectionTestFingerprint = null,
                vaultSaveError = null,
            )
        }
        if (oldVaultRemovalFailed) {
            saveVaultedCredentialsNowArgs.onShowSnackbar("Stored in your vault, but the old vault key couldn't be removed.")
        }
        saveVaultedCredentialsNowArgs.onSuccess(updatedAsset, ensured.createdPreset)
    }

    private suspend fun removePreviousVaultCredential(
        previousVaultId: String?,
        enrolledId: String,
    ): Boolean {
        if (previousVaultId == null || previousVaultId == enrolledId) return false
        return deleteVaultCredentialBestEffort(
            deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
            loggingPort = loggingPort,
            tag = TAG,
            vaultCredentialId = previousVaultId,
            isStillReferenced = { id ->
                apiProviderUseCases
                    .getApiModelAssets()
                    .first()
                    .any { it.credentials.byokVaultCredentialId == id }
            },
        )
    }

    private fun findPersistedVaultAsset(
        assets: List<com.browntowndev.enclave.domain.model.config.ApiModelAsset>,
        enrolledMetadataId: String,
        existingCredentialsId: String?,
    ): com.browntowndev.enclave.domain.model.config.ApiModelAsset {
        val enrolledAlias = ByokVaultCredentialMarker.aliasFor(enrolledMetadataId)
        return assets.firstOrNull { it.credentials.credentialAlias == enrolledAlias }
            ?: assets.firstOrNull { it.credentials.id.value == existingCredentialsId }
            ?: error("Enrolled vault credential row not found")
    }

    private data class EnsuredDefaultPreset(
        val asset: com.browntowndev.enclave.domain.model.config.ApiModelAsset,
        val createdPreset: ApiModelConfigUi?,
    )

    private suspend fun ensureDefaultPreset(
        provider: ApiProvider,
        persistedAsset: com.browntowndev.enclave.domain.model.config.ApiModelAsset,
        existingCredentialsId: String?,
    ): EnsuredDefaultPreset {
        if (existingCredentialsId != null) {
            return EnsuredDefaultPreset(asset = persistedAsset, createdPreset = null)
        }
        val configId =
            apiProviderUseCases
                .saveApiPreset(
                    provider = provider,
                    parentCredentialsId = persistedAsset.credentials.id,
                    defaultReasoningEffort =
                        apiProviderUseCases.applyApiModelMetadataDefaults.defaultReasoningEffort(
                            provider = provider,
                            modelId = "",
                        ),
                    draft =
                        ApiPresetDraft(
                            credentialsId = persistedAsset.credentials.id,
                            modelId = "",
                            displayName = "Default Preset",
                            temperature = provider.defaultPresetTemperature(),
                        ),
                ).getOrThrow()
        val refreshedAsset =
            apiProviderUseCases
                .getApiModelAssets()
                .first { list -> list.any { it.credentials.id == persistedAsset.credentials.id } }
                .first { it.credentials.id == persistedAsset.credentials.id }
        val createdPreset =
            refreshedAsset.configurations
                .firstOrNull { it.id == configId }
                ?.let(apiModelAssetUiMapper::mapConfig)
        return EnsuredDefaultPreset(asset = refreshedAsset, createdPreset = createdPreset)
    }

    private companion object {
        const val TAG = "ByokVaultProvidersCoordinator"
    }
}
