package com.browntowndev.enclave.application.port.security

interface VaultMetadataPort {
    suspend fun getVaultSalt(): String?

    suspend fun saveVaultSalt(salt: String)

    suspend fun getVaultVerificationData(): String?

    /**
     * Persists the verification ciphertext locally. Pass `null` to remove the entry — used by
     * the clobber/adopt flow when the cloud-supplied verification is itself absent and the
     * stale local ciphertext must not survive.
     */
    suspend fun saveVaultVerificationData(ciphertext: String?)

    /**
     * Returns the locally cached `Base64(iv || aesGcm(KEK, dek))` blob, or `null` if no
     * vault has been created yet on this device.
     */
    suspend fun getWrappedDek(): String?

    /**
     * Persists the wrapped DEK locally so the vault can be unlocked offline on subsequent runs.
     * Pass `null` to clear the local entry (e.g. clobber-on-mismatch flow).
     */
    suspend fun saveWrappedDek(wrappedDek: String?)

    /**
     * Persists salt and wrapped DEK together (ENC-356 slice D KDF rewrap). Stores that can
     * write both keys in one transaction override this with a single atomic edit; the default
     * is sequential. Either way the unlock fallback tolerates a crash between the two writes
     * because the salt bytes do not change during a rewrap, only their declared iteration
     * count and the wrapped blob.
     */
    suspend fun saveSaltAndWrappedDek(
        salt: String,
        wrappedDek: String,
    ) {
        saveVaultSalt(salt)
        saveWrappedDek(wrappedDek)
    }

    /**
     * Clears all locally persisted vault metadata (salt, verification ciphertext, wrapped DEK).
     */
    suspend fun clear() {
        saveVaultVerificationData(null)
        saveWrappedDek(null)
    }
}
