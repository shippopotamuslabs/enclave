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

    /**
     * Deletes one previously staged file by its store URI (ENC-1096):
     * the CAC path discards a gate-refused candidate so no unpublished
     * copy stays on disk. Only files this store staged are eligible;
     * unknown or foreign URIs are a no-op. Returns true when a file was
     * deleted; callers treat false as best-effort cleanup failure.
     */
    suspend fun discard(uri: String): Boolean
}
