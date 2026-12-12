package com.browntowndev.enclave.application.port.security

/**
 * Typed outbound port for the CAC MCP password (ENC-379/ENC-380).
 *
 * Unlike the generic alias-based [ApiKeyProviderPort], callers cannot pick
 * or mistype a credential alias: storage, pending-sync marking, and vault
 * sync all stay behind the single CAC alias in the infrastructure layer.
 * Implemented by the data layer.
 */
interface CacCredentialPort {
    suspend fun getCacMcpPassword(): String?

    suspend fun saveCacMcpPassword(password: String)

    suspend fun clearCacMcpPassword()
}
