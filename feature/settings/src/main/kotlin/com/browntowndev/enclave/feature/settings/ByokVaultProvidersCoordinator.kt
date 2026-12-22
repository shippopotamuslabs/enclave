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
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
        ): Boolean =
            try {
                deleteByokVaultCredentialUseCase(vaultCredentialId)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.error(TAG, "Failed to delete BYOK vault credential", e)
                onShowSnackbar(byokVaultErrorMessage(e, ByokVaultOperation.DELETE))
                false
            }

        /**
         * Returns true when the enroll branch handled this save (toggle on,
         * signed in, non-blank key, proxy-capable provider, new or
         * already-vaulted asset); false means the caller keeps the legacy path.
         */
        fun onSaveVaultedCredentialsIfWanted(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assetDraft: ApiModelAssetUi,
            isSignedIn: Boolean,
            onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
            onShowSnackbar: (String) -> Unit,
        ): Boolean {
            val provider = assetDraft.provider.toDomain()
            val existingCredentialsId = assetDraft.credentialsId.takeIf { it.isNotEmpty() }
            val wanted =
                apiState.value.storeInVault &&
                    isSignedIn &&
                    currentApiKey.value.isNotBlank() &&
                    provider.supportsByokVaultProxyChat &&
                    (existingCredentialsId == null || assetDraft.byokVaultCredentialId != null)
            if (!wanted) return false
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
            return true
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
                var oldVaultRemovalFailed = false
                try {
                    // The vault proxy drives the provider's canonical
                    // endpoint only, so a custom base URL is never
                    // forwarded (null enrolls the canonical base) — and
                    // custom headers are not forwarded by the proxy either.
                    val metadata =
                        enrollByokVaultCredentialUseCase(
                            provider = provider,
                            label = assetDraft.displayName,
                            apiKey = currentApiKey.value,
                            existingCredentialsId = existingCredentialsId?.let(::ApiCredentialsId),
                            baseUrl = null,
                        )
                    val previousVaultId = assetDraft.byokVaultCredentialId
                    if (previousVaultId != null && previousVaultId != metadata.id) {
                        try {
                            deleteByokVaultCredentialUseCase(previousVaultId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            oldVaultRemovalFailed = true
                            loggingPort.error(TAG, "Failed to remove replaced BYOK vault credential", e)
                        }
                    }
                    val enrolledAlias = ByokVaultCredentialMarker.aliasFor(metadata.id)
                    val assets = apiProviderUseCases.getApiModelAssets().first()
                    var persistedAsset =
                        assets.firstOrNull { it.credentials.credentialAlias == enrolledAlias }
                            ?: assets.firstOrNull { it.credentials.id.value == existingCredentialsId }
                            ?: error("Enrolled vault credential row not found")
                    var createdPreset: ApiModelConfigUi? = null
                    if (existingCredentialsId == null) {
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
                        persistedAsset =
                            apiProviderUseCases
                                .getApiModelAssets()
                                .first { list -> list.any { it.credentials.id == persistedAsset.credentials.id } }
                                .first { it.credentials.id == persistedAsset.credentials.id }
                        createdPreset =
                            persistedAsset.configurations
                                .firstOrNull { it.id == configId }
                                ?.let(apiModelAssetUiMapper::mapConfig)
                    }
                    val updatedAsset = apiModelAssetUiMapper.map(persistedAsset)
                    currentApiKey.value = ""
                    apiState.update { state ->
                        state.copy(
                            selectedAsset = updatedAsset,
                            assetDraft = updatedAsset,
                            presetDraft = createdPreset ?: state.presetDraft,
                            selectedReusableApiCredentialAlias = null,
                            selectedReusableApiCredentialName = null,
                            discoveredApiModelScope = updatedAsset.toDiscoveryScope(),
                            connectionTestStatus = ApiConnectionTestStatus.IDLE,
                            connectionTestFingerprint = null,
                            storeInVault = false,
                            vaultSaveError = null,
                        )
                    }
                    if (oldVaultRemovalFailed) {
                        onShowSnackbar("Stored in your vault, but the old vault key couldn't be removed.")
                    }
                    onSuccess(updatedAsset, createdPreset)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Failed to store BYOK credential in vault", e)
                    apiState.update { it.copy(vaultSaveError = byokVaultErrorMessage(e, ByokVaultOperation.STORE)) }
                }
            }
        }

    private companion object {
        const val TAG = "ByokVaultProvidersCoordinator"
    }
}
