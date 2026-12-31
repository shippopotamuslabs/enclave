package com.browntowndev.enclave.application.media

import com.browntowndev.enclave.domain.model.media.MediaFileReadResult

import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat

import com.browntowndev.enclave.application.port.security.CryptoManagerPort

/**
 * Byte-level encrypt/decrypt for [EncryptedMediaFileFormat] blobs (ENC-356 slice C).
 *
 * Pure and synchronous (no file IO): file handling, legacy migration, and atomic
 * rewrite live in the `:core:infrastructure:data` `EncryptedMediaFileStore`; Coil and inference
 * consumers use this cipher directly on bytes they already loaded.
 *
 * Locked-vault contract matches slices A/B: both directions fail closed. Legacy
 * plaintext (no magic header) is returned verbatim only while unlocked, so a
 * locked vault never serves plaintext media bytes.
 */
class EncryptedMediaFileCipher(
    private val cryptoManager: CryptoManagerPort,
) {
    fun isUnlocked(): Boolean = cryptoManager.isDeviceKeyAvailable()

    fun isEncrypted(bytes: ByteArray): Boolean = EncryptedMediaFileFormat.isEncrypted(bytes)

    fun encrypt(plaintext: ByteArray): Result<ByteArray> {
        if (!isUnlocked()) {
            return Result.failure(IllegalStateException("Encryption session locked"))
        }
        return cryptoManager.encryptBytes(plaintext).map { EncryptedMediaFileFormat.withHeader(it) }
    }

    fun decryptStored(stored: ByteArray): MediaFileReadResult {
        if (!isUnlocked()) return MediaFileReadResult.Locked
        val payload =
            EncryptedMediaFileFormat.stripHeader(stored)
                ?: return MediaFileReadResult.Ok(stored, wasLegacyPlaintext = true)
        return cryptoManager.decryptBytes(payload).fold(
            onSuccess = { MediaFileReadResult.Ok(it, wasLegacyPlaintext = false) },
            onFailure = { MediaFileReadResult.Corrupt(it.message ?: "Media decrypt failed") },
        )
    }
}
