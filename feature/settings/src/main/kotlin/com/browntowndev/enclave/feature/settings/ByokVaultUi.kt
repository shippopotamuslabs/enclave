package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException

internal const val BYOK_VAULT_STORED_NOTE = "Stored in your vault. The key is not on this device."
internal const val BYOK_VAULT_DELETE_LABEL = "Delete from vault"
internal const val BYOK_VAULT_TEST_CONNECTION_NOTE =
    "Vault credentials are used through your vault and can't be tested here."

/**
 * ENC-1165: vault enrollment is the only credential save path for
 * proxy-chat providers (no toggle, no device-key save). Derived
 * from the code-only gate [vaultBlockedReasonCode]: true exactly
 * when no blocked branch applies (signed in, a proxy-chat-capable
 * provider, and a new or already-vaulted asset), without building a
 * [BlockedSaveReason]. The screen uses it only to disable the
 * custom base-URL field (the proxy drives canonical endpoints).
 */
internal fun byokVaultEnrollmentApplies(
    isSignedIn: Boolean,
    provider: ApiProvider,
    credentialsId: String,
    vaultCredentialId: String?,
): Boolean =
    vaultBlockedReasonCode(
        isSignedIn = isSignedIn,
        provider = provider,
        existingCredentialsId = credentialsId.takeIf { it.isNotEmpty() },
        vaultCredentialId = vaultCredentialId,
    ) == null

/** ENC-1168: the one vault log tag, defined here and referenced by the vault coordinator. */
internal const val BYOK_VAULT_LOG_TAG = "ByokVaultProvidersCoordinator"

/**
 * One blocked-save branch (ENC-1168): snackbar copy plus the blocked
 * reason, the provider, and the row shape; the telemetry error type
 * derives from the reason alone.
 */
internal data class BlockedSaveReason(
    val message: String,
    val reasonCode: VaultBlockedReason,
    val provider: ApiProvider,
    val rowShape: VaultRowShape,
) {
    val errorType: OperationErrorType
        get() = reasonCode.errorType
}

/**
 * ENC-1168: the draft's vault values, derived once (S1): the existing
 * vault credential id is alias-first (the mapper clears
 * `byokVaultCredentialId` for non-proxy providers while the raw
 * `vaulted:<id>` alias survives a provider switch), and [isVaulted]
 * is the raw alias-marker presence.
 */
internal data class DraftVaultValues(
    val existingVaultCredentialId: String?,
    val isVaulted: Boolean,
)

internal fun ApiModelAssetUi.draftVaultValues(): DraftVaultValues {
    val aliasVaultCredentialId = ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentialAlias)
    return DraftVaultValues(
        existingVaultCredentialId = aliasVaultCredentialId ?: byokVaultCredentialId,
        isVaulted = aliasVaultCredentialId != null,
    )
}

/**
 * Code-only gate for a typed-key save (ENC-1168): the blocked branch
 * code in gate order (signed out, unsupported provider, legacy
 * device-key row), or null when the save is in scope for vault
 * enrollment. This function is the single owner of the gate
 * conditions and constructs no [BlockedSaveReason]: the coordinator
 * gate builds one from the returned code at save time, and
 * [byokVaultEnrollmentApplies] derives from the null check alone.
 */
internal fun vaultBlockedReasonCode(
    isSignedIn: Boolean,
    provider: ApiProvider,
    existingCredentialsId: String?,
    vaultCredentialId: String?,
): VaultBlockedReason? =
    when {
        !isSignedIn -> VaultBlockedReason.AUTH_UNAUTHENTICATED
        !provider.supportsByokVaultProxyChat -> VaultBlockedReason.PROVIDER_UNSUPPORTED
        existingCredentialsId != null && vaultCredentialId == null -> VaultBlockedReason.LEGACY_DEVICE_CREDENTIAL
        else -> null
    }

/**
 * Builds the blocked branch (snackbar copy plus telemetry codes) for
 * a [code] from [vaultBlockedReasonCode] (or the salvage code), at
 * save time, carrying the [provider] and [rowShape] derived from
 * the draft by the caller.
 */
internal fun blockedSaveReason(
    code: VaultBlockedReason,
    provider: ApiProvider,
    rowShape: VaultRowShape,
): BlockedSaveReason {
    val message =
        when (code) {
            VaultBlockedReason.AUTH_UNAUTHENTICATED ->
                "Sign in to store your provider key in your vault."
            VaultBlockedReason.PROVIDER_UNSUPPORTED ->
                "${provider.displayName} cloud chat is not available through Enclave functions yet."
            VaultBlockedReason.LEGACY_DEVICE_CREDENTIAL ->
                "Delete this credential and re-add it to store the key in your vault."
            VaultBlockedReason.DEVICE_KEY_RETIRED ->
                "Keys stored on this device can no longer be used. Store the key in your vault instead."
        }
    return BlockedSaveReason(
        message = message,
        reasonCode = code,
        provider = provider,
        rowShape = rowShape,
    )
}

/**
 * Salvage blocked branch (ENC-1168): the blank-key salvage path only
 * reaches its two sub-branches (signed out → auth, signed in →
 * device-key-retired); code selection stays here and delegates to
 * [blockedSaveReason].
 */
internal fun salvageBlockedReason(
    isSignedIn: Boolean,
    provider: ApiProvider,
    rowShape: VaultRowShape,
): BlockedSaveReason =
    blockedSaveReason(
        code =
            if (!isSignedIn) {
                VaultBlockedReason.AUTH_UNAUTHENTICATED
            } else {
                VaultBlockedReason.DEVICE_KEY_RETIRED
            },
        provider = provider,
        rowShape = rowShape,
    )

/**
 * Row shape code for blocked-save outcomes (ENC-1168 amendment): the
 * shape of the stored row the save was attempted over, derived from
 * the draft only. Fixed codes, never credential id values.
 * [isVaulted] comes from the raw `vaulted:<id>` draft alias marker:
 * the mapper clears `byokVaultCredentialId` for non-proxy providers.
 */
internal fun vaultSaveRowShapeCode(
    existingCredentialsId: String?,
    isVaulted: Boolean,
): VaultRowShape =
    when {
        isVaulted -> VaultRowShape.VAULTED_CREDENTIAL
        existingCredentialsId != null -> VaultRowShape.LEGACY_DEVICE_CREDENTIAL
        else -> VaultRowShape.NEW_CREDENTIAL
    }

internal enum class ByokVaultOperation {
    STORE,
    DELETE,
}

/** Plain distinct copy for vault failures; never echoes server text or keys. */
internal fun byokVaultErrorMessage(
    error: Throwable,
    operation: ByokVaultOperation,
): String =
    when (error) {
        is ProvidedInferenceException.Unauthenticated ->
            "Your session has expired. Sign in again and try again."
        is ProvidedInferenceException.EntitlementRequired ->
            if (operation == ByokVaultOperation.STORE) {
                "Vault storage is not available for this account."
            } else {
                "Couldn't delete this vault credential. Check your connection and try again."
            }
        is ProvidedInferenceException.RateLimited ->
            "The vault is busy right now. Try again in a moment."
        is ProvidedInferenceException.AllowanceExhausted ->
            if (operation == ByokVaultOperation.STORE) {
                "Vault storage is not available for this account."
            } else {
                "Couldn't delete this vault credential. Check your connection and try again."
            }
        else ->
            if (operation == ByokVaultOperation.STORE) {
                "Couldn't store this key in your vault. Check your connection and try again."
            } else {
                "Couldn't delete this vault credential. Check your connection and try again."
            }
    }

/**
 * Best-effort server delete of a replaced vault credential (ENC-1165
 * review F9/F4): skipped while [isStillReferenced] reports another
 * local row/slot still carries the same `vaulted:<id>` marker, so a
 * shared credential is never deleted out from under its survivors.
 * Evaluated by callers after their own store/delete has landed.
 * Returns true only when a delete was attempted and failed (chat
 * replace flow surfaces this in its snackbar); failures are logged,
 * never thrown (cancellation aside).
 */
internal suspend fun deleteVaultCredentialBestEffort(
    deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
    loggingPort: LoggingPort,
    tag: String,
    vaultCredentialId: String?,
    isStillReferenced: suspend (String) -> Boolean,
): Boolean =
    deleteVaultCredentialBestEffortCapturing(
        deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
        loggingPort = loggingPort,
        tag = tag,
        vaultCredentialId = vaultCredentialId,
        isStillReferenced = isStillReferenced,
    ) != null

/**
 * Same best-effort delete as [deleteVaultCredentialBestEffort], but
 * returns the caught failure (still logged, never thrown,
 * cancellation aside) so the rotation-cleanup path can emit its
 * delete outcome. Null on success or skip.
 */
internal suspend fun deleteVaultCredentialBestEffortCapturing(
    deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
    loggingPort: LoggingPort,
    tag: String,
    vaultCredentialId: String?,
    isStillReferenced: suspend (String) -> Boolean,
): Throwable? {
    if (vaultCredentialId == null) return null
    if (isStillReferenced(vaultCredentialId)) return null
    return try {
        deleteByokVaultCredentialUseCase(vaultCredentialId)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The local marker/row is already replaced or gone; an orphaned
        // server credential is harmless and a later cleanup can remove it.
        loggingPort.error(tag, "Failed to best-effort delete replaced vault credential", e)
        e
    }
}

internal data class EnrollByServerIdAndStoreMarkerArgs(
    val enrollVaultCredentialByServerIdUseCase: EnrollVaultCredentialByServerIdUseCase,
    val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
    val loggingPort: LoggingPort,
    val tag: String,
    val serverProviderId: String,
    val label: String,
    val pendingKey: String,
    val previousVaultCredentialId: String?,
    val isStillReferenced: suspend (String) -> Boolean,
    val storeMarker: suspend (String) -> Unit,
)

/**
 * Enroll-and-store sequence shared by the search and media delegates
 * (ENC-1165 review F9): the plaintext key goes only to the enroll
 * call, [storeMarker] persists the `vaulted:<id>` marker locally, then
 * the replaced server credential is removed best-effort (see
 * [deleteVaultCredentialBestEffort]). Returns the vault credential id.
 */
internal suspend fun enrollByServerIdAndStoreMarker(enrollByServerIdAndStoreMarkerArgs: EnrollByServerIdAndStoreMarkerArgs): String {
    val vaultCredentialId =
        enrollByServerIdAndStoreMarkerArgs.enrollVaultCredentialByServerIdUseCase(
            serverProviderId = enrollByServerIdAndStoreMarkerArgs.serverProviderId,
            label = enrollByServerIdAndStoreMarkerArgs.label,
            apiKey = enrollByServerIdAndStoreMarkerArgs.pendingKey,
        )
    enrollByServerIdAndStoreMarkerArgs.storeMarker(ByokVaultCredentialMarker.aliasFor(vaultCredentialId))
    if (enrollByServerIdAndStoreMarkerArgs.previousVaultCredentialId != null &&
        enrollByServerIdAndStoreMarkerArgs
            .previousVaultCredentialId != vaultCredentialId
    ) {
        deleteVaultCredentialBestEffort(
            deleteByokVaultCredentialUseCase = enrollByServerIdAndStoreMarkerArgs.deleteByokVaultCredentialUseCase,
            loggingPort = enrollByServerIdAndStoreMarkerArgs.loggingPort,
            tag = enrollByServerIdAndStoreMarkerArgs.tag,
            vaultCredentialId = enrollByServerIdAndStoreMarkerArgs.previousVaultCredentialId,
            isStillReferenced = enrollByServerIdAndStoreMarkerArgs.isStillReferenced,
        )
    }
    return vaultCredentialId
}
