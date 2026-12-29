package com.browntowndev.enclave.application.port.repository

/**
 * Encrypted local byte storage for kept Library files (ENC-1091): writes
 * plaintext bytes to vault-encrypted storage and returns the `file://`
 * local URI. Throws when the vault is locked; callers queue and retry
 * after unlock instead of acking upstream custody (ENC-1091 transfer rule).
 */
interface LibraryFileStorePort {
    suspend fun storeEncrypted(
        bytes: ByteArray,
        fileName: String,
    ): String
}
