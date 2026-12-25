package com.browntowndev.enclave.application.port.security

/**
 * Typed outbound port for the CAC MCP password (ENC-379/ENC-380).
 *
 * Unlike the generic alias-based [ApiKeyProviderPort], callers cannot pick
 * or mistype a credential alias: the device-local copy stays behind the
 * single CAC alias in the infrastructure layer and never enters
 * `api_keys` sync (ENC-1100). The implementation also owns the
 * server-side BYOK vault backup copy: save enrolls it, clear deletes
 * it when its id is known, and the first read with no local copy
 * restores it once. Implemented by the data layer.
 */
interface CacCredentialPort {
    suspend fun getCacMcpPassword(): String?

    suspend fun saveCacMcpPassword(password: String)

    suspend fun clearCacMcpPassword()
}
