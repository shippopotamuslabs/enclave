package com.browntowndev.enclave.application.port.security

/** CAC password owner: device-local copy plus its vault backup. */
interface CacCredentialPort {
    suspend fun getCacMcpPassword(): String?

    suspend fun saveCacMcpPassword(password: String)

    suspend fun clearCacMcpPassword()

    /** Full-wipe clear for account/data cleanup; queues no sync delete. */
    suspend fun wipeCacMcpPassword()
}
