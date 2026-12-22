package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider

internal const val BYOK_VAULT_TOGGLE_TITLE = "Store in my vault"
internal const val BYOK_VAULT_TOGGLE_SUBTITLE =
    "Your key is encrypted on the server and is not stored on this device."
internal const val BYOK_VAULT_STORED_NOTE = "Stored in your vault. The key is not on this device."
internal const val BYOK_VAULT_DELETE_LABEL = "Delete from vault"
internal const val BYOK_VAULT_TEST_CONNECTION_NOTE =
    "Vault credentials are used through your vault and can't be tested here."

/**
 * The vault toggle shows only while signed in (Provided picker precedent)
 * for providers the vault proxy can drive. Enrollment is offered for a new
 * asset or to replace the key on an already-vaulted asset; an existing
 * asset with a local key cannot be converted here, because the blank-key
 * save that writes the vault marker keeps the existing local key.
 */
internal fun byokVaultToggleVisible(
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
