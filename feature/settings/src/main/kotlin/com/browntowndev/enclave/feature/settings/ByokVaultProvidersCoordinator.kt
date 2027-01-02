package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.BlockedSaveReason
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialOutcome
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.VaultEnrollPersistenceException
import com.browntowndev.enclave.application.usecase.byok.VaultLegacyKeyClearException
import com.browntowndev.enclave.application.usecase.byok.VaultRowShape
import com.browntowndev.enclave.application.usecase.byok.blockedSaveReason
import com.browntowndev.enclave.application.usecase.byok.shouldBlankSaveUpdateVaultMetadata
import com.browntowndev.enclave.application.usecase.byok.vaultBlockedReasonCode
import com.browntowndev.enclave.application.usecase.byok.vaultSaveRowShapeCode
import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.supportsOpenAiApiMode
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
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
    val rowShape: VaultRowShape,
    val existingCredentialsId: String?,
    val existingVaultCredentialId: String?,
    val isSignedIn: Boolean,
    val onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
    val onShowSnackbar: (String) -> Unit,
)

/** Launch scope plus the save-session state flows one vault save runs against (ENC-1438 grouping). */
internal data class VaultSaveSession(
    val scope: CoroutineScope,
    val apiState: MutableStateFlow<ApiProvidersTransientState>,
    val currentApiKey: MutableStateFlow<String>,
)

/** Success/snackbar callbacks one vault save reports through (ENC-1438 grouping). */
internal data class VaultSaveCallbacks(
    val onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
    val onShowSnackbar: (String) -> Unit,
)

/** Existing vault row one re-save targets: provider, row shape, and prior credential ids (ENC-1438 grouping). */
internal data class VaultSaveTarget(
    val provider: ApiProvider,
    val rowShape: VaultRowShape,
    val existingCredentialsId: String?,
    val existingVaultCredentialId: String?,
)

/**
 * Outcome of the vault-save gate (ENC-1165 review F10): [blockedSaveReason]
 * in ByokVaultUi.kt owns the gate conditions and computes
 * the blocked reason once here; the parent never re-derives them.
 */
internal sealed interface VaultedCredentialSaveOutcome {
    /** The vault enroll branch owns this save. */
    data object Handled : VaultedCredentialSaveOutcome

    /** Blank key: no enrollment applies; the parent handles the save and reuses the carried [provider] and [rowShape] for its salvage branch. */
    data class NotApplicable(
        val provider: ApiProvider,
        val rowShape: VaultRowShape,
    ) : VaultedCredentialSaveOutcome

    /** Typed key that cannot enroll; [reason] carries the snackbar copy and telemetry codes. */
    data class Blocked(
        val reason: BlockedSaveReason,
    ) : VaultedCredentialSaveOutcome
}

/**
 * One vault-delete request (ENC-1168): built once at each entry
 * point (sheet confirm or editor), resolved there, and threaded
 * unchanged to the coordinator. [provider] is the provider resolved
 * at click time (before the local row was deleted); null when no
 * held asset matched (editor path only; the sheet path always
 * carries the tapped asset's provider).
 */
internal data class VaultDeleteRequest(
    val credentialsId: ApiCredentialsId,
    val vaultCredentialId: String,
    val provider: ApiProvider?,
)

/**
 * Click-time vault-delete provider lookup: from the
 * candidates the caller captured from the already-collected asset
 * state (the selected asset, then its draft). A credentials-id
 * match wins over a vault-marker match. Null when no held asset
 * matches.
 */
internal fun resolveVaultDeleteProvider(
    candidates: List<ApiModelAssetUi>,
    credentialsId: String,
    vaultCredentialId: String,
): ApiProvider? =
    candidates.firstOrNull { it.credentialsId == credentialsId }?.provider?.toDomain()
        ?: candidates
            .firstOrNull {
                it.draftVaultValues().existingVaultCredentialId == vaultCredentialId
            }?.provider
            ?.toDomain()

// ByokProvidersCoordinator is the composition root that constructs this
// sub-coordinator manually, so it declares no @Inject constructor.
internal class ByokVaultProvidersCoordinator(
    private val apiProviderUseCases: SettingsApiProviderUseCases,
    private val apiModelAssetUiMapper: ApiModelAssetUiMapper,
    private val saveByokCredentialUseCase: SaveByokCredentialUseCase,
    private val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
    private val outcomeEmitter: ByokVaultOutcomeEmitter,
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
        // One snapshot at the start (ENC-1168) for the still-referenced check.
        val assets = apiProviderUseCases.getApiModelAssets().first()
        // F4: another row may still share this vault marker (blank-key
        // saves share it); the server credential must survive for it.
        val stillReferenced =
            assets.any { it.credentials.byokVaultCredentialId == vaultCredentialId }
        if (stillReferenced) return true
        return try {
            deleteByokVaultCredentialUseCase(vaultCredentialId)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.e(TAG, "Failed to delete BYOK vault credential", e)
            onShowSnackbar(byokVaultErrorMessage(e, ByokVaultOperation.DELETE))
            // The provider (resolved at click time, before the local
            // row was deleted) is the only source: the start snapshot
            // cannot resolve further (stillReferenced already proved
            // the marker absent from it). The segment is omitted when
            // no provider resolved.
            outcomeEmitter.emitDeleteFailure(e)
            false
        }
    }

    /**
     * Vault-save gate (ENC-1165): a typed key enrolls when signed in
     * and the provider supports proxy chat (new, already vaulted, or
     * legacy device-key rows, which migrate inline per ENC-1172); a
     * typed key that cannot enroll is
     * [VaultedCredentialSaveOutcome.Blocked] carrying the reason
     * computed here (the parent emits and shows it); a blank key on
     * a saved vaulted credential updates its vault metadata; any
     * other blank key is [VaultedCredentialSaveOutcome.NotApplicable]
     * and the caller handles the blank-key edit / vault-marker
     * sharing salvage.
     */
    fun onSaveVaultedCredentialsIfWanted(
        session: VaultSaveSession,
        assetDraft: ApiModelAssetUi,
        isSignedIn: Boolean,
        callbacks: VaultSaveCallbacks,
    ): VaultedCredentialSaveOutcome {
        val provider = assetDraft.provider.toDomain()
        val existingCredentialsId = assetDraft.credentialsId.takeIf { it.isNotEmpty() }
        val draftVaultValues = assetDraft.draftVaultValues()
        val rowShape =
            vaultSaveRowShapeCode(
                existingCredentialsId = existingCredentialsId,
                isVaulted = draftVaultValues.isVaulted,
            )
        if (session.currentApiKey.value.isBlank()) {
            val isBlankVaultedEdit =
                shouldBlankSaveUpdateVaultMetadata(
                    isSignedIn = isSignedIn,
                    credentialsId = ApiCredentialsId(existingCredentialsId.orEmpty()),
                    vaultCredentialId = draftVaultValues.existingVaultCredentialId,
                    hasReusableSelection =
                        session.apiState.value.selectedReusableApiCredentialAlias != null,
                )
            if (!isBlankVaultedEdit) {
                return VaultedCredentialSaveOutcome.NotApplicable(provider = provider, rowShape = rowShape)
            }
            onSaveVaultedCredentials(
                session = session,
                assetDraft = assetDraft,
                target =
                    VaultSaveTarget(
                        provider = provider,
                        rowShape = rowShape,
                        existingCredentialsId = existingCredentialsId,
                        existingVaultCredentialId = draftVaultValues.existingVaultCredentialId,
                    ),
                isSignedIn = isSignedIn,
                callbacks = callbacks,
            )
            return VaultedCredentialSaveOutcome.Handled
        }
        // One owner (ENC-1168): the code-only gate defines refusal;
        // its absence is the wanted/in-scope predicate. The reason
        // (copy plus codes) is built from the code here, at save time.
        // The alias-derived id wins: the mapper clears
        // byokVaultCredentialId for non-proxy providers while the raw
        // vaulted:<id> alias survives a provider switch, so a vaulted
        // draft must not read as a legacy device-key row.
        val blockedCode =
            vaultBlockedReasonCode(
                isSignedIn = isSignedIn,
                provider = provider,
            )
        if (blockedCode != null) {
            return VaultedCredentialSaveOutcome.Blocked(blockedSaveReason(blockedCode, provider, rowShape))
        }
        onSaveVaultedCredentials(
            session = session,
            assetDraft = assetDraft,
            target =
                VaultSaveTarget(
                    provider = provider,
                    rowShape = rowShape,
                    existingCredentialsId = existingCredentialsId,
                    existingVaultCredentialId = draftVaultValues.existingVaultCredentialId,
                ),
            isSignedIn = isSignedIn,
            callbacks = callbacks,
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
    fun onSaveVaultedCredentials(
        session: VaultSaveSession,
        assetDraft: ApiModelAssetUi,
        target: VaultSaveTarget,
        isSignedIn: Boolean,
        callbacks: VaultSaveCallbacks,
    ) {
        session.scope.launch {
            val args =
                SaveVaultedCredentialsNowArgs(
                    apiState = session.apiState,
                    currentApiKey = session.currentApiKey,
                    assetDraft = assetDraft,
                    provider = target.provider,
                    rowShape = target.rowShape,
                    existingCredentialsId = target.existingCredentialsId,
                    existingVaultCredentialId = target.existingVaultCredentialId,
                    isSignedIn = isSignedIn,
                    onSuccess = callbacks.onSuccess,
                    onShowSnackbar = callbacks.onShowSnackbar,
                )
            // ENC-1165: finally clears the in-flight flag (set by the parent
            // coordinator) on success, handled failure, and cancellation.
            try {
                val metadata = enrollVaultCredentialOrNull(args) ?: return@launch
                try {
                    saveVaultedCredentialsNow(args, metadata)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleSaveFailure(e, args)
                }
            } finally {
                args.apiState.clearSavingCredentials()
            }
        }
    }

    // ENC-1168: enroll failures carry vault_enroll_failed;
    // once enroll returns, post-enroll steps carry
    // vault_save_failed. The phase is encoded by the try
    // structure itself, so exactly one handler emits exactly
    // once. A persistence failure thrown by the enroll invoke
    // carries SAVE_FAILED with its unwrapped cause as the error.
    // Returns the enrolled metadata, or null when the failure was
    // already handled here.
    private suspend fun enrollVaultCredentialOrNull(args: SaveVaultedCredentialsNowArgs): ByokVaultCredential? =
        try {
            when (
                val outcome =
                    saveByokCredentialUseCase(
                        credentials =
                            ApiCredentials(
                                id = ApiCredentialsId(args.existingCredentialsId.orEmpty()),
                                displayName = args.assetDraft.displayName,
                                provider = args.provider,
                                baseUrl = args.assetDraft.baseUrl,
                                credentialAlias = args.assetDraft.credentialAlias,
                                openaiApiMode =
                                    if (args.provider.supportsOpenAiApiMode) {
                                        args.assetDraft.openaiApiMode.toDomain()
                                    } else {
                                        null
                                    },
                            ),
                        apiKey = args.currentApiKey.value,
                        isSignedIn = args.isSignedIn,
                        hasReusableSelection =
                            args.apiState.value.selectedReusableApiCredentialAlias != null,
                    )
            ) {
                is SaveByokCredentialOutcome.Enrolled -> outcome.metadata
                is SaveByokCredentialOutcome.Updated -> outcome.metadata
                is SaveByokCredentialOutcome.SavedLocally -> {
                    handleSaveFailure(
                        IllegalStateException("Vault save returned a local-only save."),
                        args,
                    )
                    null
                }
                is SaveByokCredentialOutcome.Blocked -> {
                    handleSaveFailure(
                        InferenceModelNotConfiguredException(outcome.reason.message),
                        args,
                    )
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultEnrollPersistenceException) {
            handleSaveFailure(e.persistenceCause, args)
            null
        } catch (e: VaultLegacyKeyClearException) {
            handleSaveFailure(e.clearCause, args)
            null
        } catch (e: Exception) {
            handleSaveFailure(e, args)
            null
        }

    /** The one save-failure handling body (ENC-1168): log, sheet error, outcome. */
    private suspend fun handleSaveFailure(
        error: Throwable,
        args: SaveVaultedCredentialsNowArgs,
    ) {
        DebugLog.e(TAG, "Failed to store BYOK credential in vault", error)
        args.apiState.update { it.copy(vaultSaveError = byokVaultErrorMessage(error, ByokVaultOperation.STORE)) }
        outcomeEmitter.emitSaveFailure(error)
    }

    private suspend fun saveVaultedCredentialsNow(
        saveVaultedCredentialsNowArgs: SaveVaultedCredentialsNowArgs,
        metadata: ByokVaultCredential,
    ) {
        val oldVaultRemovalError =
            removePreviousVaultCredential(saveVaultedCredentialsNowArgs.existingVaultCredentialId, metadata.id)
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
        if (oldVaultRemovalError != null) {
            outcomeEmitter.emitDeleteFailure(oldVaultRemovalError)
            saveVaultedCredentialsNowArgs.onShowSnackbar("Stored in your vault, but the old vault key couldn't be removed.")
        } else {
            // ENC-1165: confirmation before onSuccess navigates (shared
            // buffered snackbar channel survives the navigation).
            saveVaultedCredentialsNowArgs.onShowSnackbar("Credentials saved")
        }
        // ENC-1172: exactly one outcome per save attempt, so the
        // migration success fires only after the post-enroll save
        // succeeds, just before onSuccess.
        if (saveVaultedCredentialsNowArgs.rowShape == VaultRowShape.LEGACY_DEVICE_CREDENTIAL) {
            outcomeEmitter.emitMigrationSuccess()
        }
        saveVaultedCredentialsNowArgs.onSuccess(updatedAsset, ensured.createdPreset)
    }

    private suspend fun removePreviousVaultCredential(
        previousVaultId: String?,
        enrolledId: String,
    ): Throwable? {
        if (previousVaultId == null || previousVaultId == enrolledId) return null
        return deleteVaultCredentialBestEffortCapturing(
            deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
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
        const val TAG = BYOK_VAULT_LOG_TAG
    }
}
