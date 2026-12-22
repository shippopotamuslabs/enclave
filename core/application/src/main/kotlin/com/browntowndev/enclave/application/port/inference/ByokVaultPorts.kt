package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/** Gen 2 function name for BYOK vault enrollment (ENC-1159). */
const val BYOK_CREDENTIAL_ENROLL_FUNCTION = "byokCredentialEnroll"

/** Gen 2 function name for BYOK vault metadata list (ENC-1159). */
const val BYOK_CREDENTIAL_LIST_FUNCTION = "byokCredentialList"

/** Gen 2 function name for BYOK vault delete (ENC-1159). */
const val BYOK_CREDENTIAL_DELETE_FUNCTION = "byokCredentialDelete"

/** Gen 2 function name for BYOK-through-proxy execution (ENC-1159). */
const val BYOK_PROXY_FUNCTION = "byokProxy"

/**
 * Server vault access for BYOK credentials (ENC-1159). Enrollment sends
 * the plaintext provider key to the vault exactly once; it is stored
 * KMS-envelope-encrypted server-side and never returns. List returns
 * metadata only. Implementations map HTTP failures onto the typed
 * [com.browntowndev.enclave.domain.model.error.ProvidedInferenceException]
 * vocabulary (401 session / 403 entitlement / 429 / upstream status).
 */
interface ByokVaultPort {
    suspend fun enroll(
        provider: ApiProvider,
        label: String,
        apiKey: String,
    ): ByokVaultCredential

    suspend fun list(): List<ByokVaultCredential>

    suspend fun delete(vaultCredentialId: String)
}
