package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/** Gen 2 function name for BYOK vault enrollment (ENC-1159). */
const val BYOK_CREDENTIAL_ENROLL_FUNCTION = "byokCredentialEnroll"

/** Gen 2 function name for BYOK vault delete (ENC-1159). */
const val BYOK_CREDENTIAL_DELETE_FUNCTION = "byokCredentialDelete"

const val BYOK_CREDENTIAL_UPDATE_FUNCTION = "byokCredentialUpdate"

/** Gen 2 function name for the CAC backup restore read. */
const val BYOK_CAC_CREDENTIAL_RESTORE_FUNCTION = "byokCacCredentialRestore"

/** Backup-only vault kind for the CAC password; no upstream API. */
const val BYOK_CAC_BACKUP_PROVIDER_ID = "cac"

/** A fetched CAC backup: vault credential id plus restored password. */
data class CacBackupCredential(
    val id: String,
    val password: String,
)

/** Gen 2 function name for BYOK live model discovery via the proxy (ENC-1035). */
const val BYOK_MODEL_DISCOVERY_FUNCTION = "byokModelDiscovery"

/**
 * Server vault access for BYOK credentials (ENC-1159). Enrollment sends
 * the plaintext provider key to the vault exactly once; it is stored
 * KMS-envelope-encrypted server-side and never returns. Implementations
 * map HTTP failures onto the typed
 * [com.browntowndev.enclave.domain.model.error.ProvidedInferenceException]
 * vocabulary (401 session / 403 entitlement / 429 / upstream status).
 */
interface ByokVaultPort {
    // Public port contract: callers pass provider, label, key, and routing fields by name
    @Suppress("LongParameterList")
    suspend fun enroll(
        provider: ApiProvider,
        label: String,
        apiKey: String,
        supersedesCredentialId: String? = null,
        baseUrl: String? = null,
        openaiApiMode: OpenAiApiMode? = null,
    ): ByokVaultCredential

    suspend fun updateMetadata(
        vaultCredentialId: String,
        label: String? = null,
        baseUrl: String? = null,
        openaiApiMode: OpenAiApiMode? = null,
    ): ByokVaultCredential

    /**
     * Enrolls under a raw server matrix provider id (chat, search, or
     * media rows) and returns only the new vault credential id. Used by
     * the search/media settings flows, whose providers are not
     * [ApiProvider] chat rows; the local marker write stays with the
     * caller's settings storage.
     */
    suspend fun enrollWithServerProviderId(
        serverProviderId: String,
        label: String,
        apiKey: String,
        supersedesCredentialId: String? = null,
    ): String

    suspend fun delete(vaultCredentialId: String)

    /**
     * Caller's newest CAC backup, or null when none exists (404).
     * The only vault read returning secret material; CAC kind only.
     */
    suspend fun fetchCacBackup(): CacBackupCredential?

    /**
     * Deletes every CAC backup of the caller except
     * [exceptCredentialId] when given. Absence is success.
     */
    suspend fun deleteAllCacBackups(exceptCredentialId: String? = null)
}
