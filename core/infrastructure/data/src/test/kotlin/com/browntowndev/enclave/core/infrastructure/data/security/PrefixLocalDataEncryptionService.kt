package com.browntowndev.enclave.core.infrastructure.data.security

import java.util.Base64

/**
 * Round-trips strings through a PCENC prefix without leaving the plaintext in the stored value.
 */
internal class PrefixLocalDataEncryptionService(
    var unlocked: Boolean = true,
) : LocalDataEncryptionService {
    override fun encryptString(
        plaintext: String,
        aad: ByteArray,
    ): String {
        if (!unlocked) throw EncryptionLockedException("locked")
        val body = Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))
        return "PCENC:v1:aes-gcm:$body"
    }

    override fun decryptString(
        stored: String,
        aad: ByteArray,
    ): String {
        if (!unlocked) throw EncryptionLockedException("locked")
        val body = stored.removePrefix("PCENC:v1:aes-gcm:")
        return String(Base64.getDecoder().decode(body), Charsets.UTF_8)
    }

    override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")

    override fun isUnlocked(): Boolean = unlocked
}
