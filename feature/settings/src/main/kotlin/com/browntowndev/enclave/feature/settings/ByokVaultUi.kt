package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCase
import com.browntowndev.enclave.application.usecase.byok.vaultBlockedReasonCode
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CancellationException

internal const val BYOK_VAULT_STORED_NOTE = "Stored in your vault. The key is not on this device."
internal const val BYOK_VAULT_DELETE_LABEL = "Delete from vault"
/**
 * ENC-1165: vault enrollment is the only credential save path for
 * proxy-chat providers (no toggle, no device-key save). Derived
 * from the code-only gate [vaultBlockedReasonCode]: true exactly
 * when no blocked branch applies (signed in and a
 * proxy-chat-capable provider; new, vaulted, and legacy rows all
 * enroll, ENC-1172), without building a
 * [BlockedSaveReason].
 */
internal fun byokVaultEnrollmentApplies(
    isSignedIn: Boolean,
    provider: ApiProvider,
): Boolean =
    vaultBlockedReasonCode(
        isSignedIn = isSignedIn,
        provider = provider,
    ) == null

/** ENC-1168: the one vault log tag, defined here and referenced by the vault coordinator. */
internal const val BYOK_VAULT_LOG_TAG = "ByokVaultProvidersCoordinator"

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

internal enum class ByokVaultOperation {
    STORE,
    DELETE,
}

private const val HTTP_STATUS_BAD_REQUEST = 400

/** Plain distinct copy for vault failures; never echoes server text or keys. */
internal fun byokVaultErrorMessage(
    error: Throwable,
    operation: ByokVaultOperation,
): String =
    when (error) {
        is InferenceModelNotConfiguredException ->
            error.message?.takeIf { it.isNotBlank() } ?: vaultGenericErrorMessage(operation)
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
        is ProvidedInferenceException.Upstream ->
            if (
                operation == ByokVaultOperation.STORE &&
                    error.status == HTTP_STATUS_BAD_REQUEST &&
                    error.code == "invalid_request"
            ) {
                "That base URL isn't valid. Use a public https:// URL without query parameters."
            } else {
                vaultGenericErrorMessage(operation)
            }
        else -> vaultGenericErrorMessage(operation)
    }

private fun vaultGenericErrorMessage(operation: ByokVaultOperation): String =
    if (operation == ByokVaultOperation.STORE) {
        "Couldn't store this key in your vault. Check your connection and try again."
    } else {
        "Couldn't delete this vault credential. Check your connection and try again."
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
    tag: String,
    vaultCredentialId: String?,
    isStillReferenced: suspend (String) -> Boolean,
): Boolean =
    deleteVaultCredentialBestEffortCapturing(
        deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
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
        DebugLog.e(tag, "Failed to best-effort delete replaced vault credential", e)
        e
    }
}

internal data class EnrollByServerIdAndStoreMarkerArgs(
    val enrollVaultCredentialByServerIdUseCase: EnrollVaultCredentialByServerIdUseCase,
    val deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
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
            tag = enrollByServerIdAndStoreMarkerArgs.tag,
            vaultCredentialId = enrollByServerIdAndStoreMarkerArgs.previousVaultCredentialId,
            isStillReferenced = enrollByServerIdAndStoreMarkerArgs.isStillReferenced,
        )
    }
    return vaultCredentialId
}
