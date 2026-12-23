package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CancellationException

internal const val BYOK_VAULT_STORED_NOTE = "Stored in your vault. The key is not on this device."
internal const val BYOK_VAULT_DELETE_LABEL = "Delete from vault"
internal const val BYOK_VAULT_TEST_CONNECTION_NOTE =
    "Vault credentials are used through your vault and can't be tested here."

/**
 * ENC-1165: vault enrollment is the only credential save path for
 * proxy-chat providers (no toggle, no device-key save). True when a
 * typed key for this draft would enroll into the vault: signed in, a
 * proxy-chat-capable provider, and a new or already-vaulted asset.
 * The screen uses it only to disable the custom base-URL field (the
 * proxy drives canonical endpoints); the coordinator re-derives the
 * same conditions at save time.
 */
internal fun byokVaultEnrollmentApplies(
    isSignedIn: Boolean,
    provider: ApiProvider,
    credentialsId: String,
    vaultCredentialId: String?,
): Boolean =
    isSignedIn &&
        provider.supportsByokVaultProxyChat &&
        (credentialsId.isEmpty() || vaultCredentialId != null)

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
): Boolean {
    if (vaultCredentialId == null) return false
    if (isStillReferenced(vaultCredentialId)) return false
    return try {
        deleteByokVaultCredentialUseCase(vaultCredentialId)
        false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The local marker/row is already replaced or gone; an orphaned
        // server credential is harmless and a later cleanup can remove it.
        loggingPort.error(tag, "Failed to best-effort delete replaced vault credential", e)
        true
    }
}

/**
 * Enroll-and-store sequence shared by the search and media delegates
 * (ENC-1165 review F9): the plaintext key goes only to the enroll
 * call, [storeMarker] persists the `vaulted:<id>` marker locally, then
 * the replaced server credential is removed best-effort (see
 * [deleteVaultCredentialBestEffort]). Returns the vault credential id.
 */
internal suspend fun enrollByServerIdAndStoreMarker(
    enrollVaultCredentialByServerIdUseCase: EnrollVaultCredentialByServerIdUseCase,
    deleteByokVaultCredentialUseCase: DeleteByokVaultCredentialUseCase,
    loggingPort: LoggingPort,
    tag: String,
    serverProviderId: String,
    label: String,
    pendingKey: String,
    previousVaultCredentialId: String?,
    isStillReferenced: suspend (String) -> Boolean,
    storeMarker: suspend (String) -> Unit,
): String {
    val vaultCredentialId =
        enrollVaultCredentialByServerIdUseCase(
            serverProviderId = serverProviderId,
            label = label,
            apiKey = pendingKey,
        )
    storeMarker(ByokVaultCredentialMarker.aliasFor(vaultCredentialId))
    if (previousVaultCredentialId != null && previousVaultCredentialId != vaultCredentialId) {
        deleteVaultCredentialBestEffort(
            deleteByokVaultCredentialUseCase = deleteByokVaultCredentialUseCase,
            loggingPort = loggingPort,
            tag = tag,
            vaultCredentialId = previousVaultCredentialId,
            isStillReferenced = isStillReferenced,
        )
    }
    return vaultCredentialId
}
