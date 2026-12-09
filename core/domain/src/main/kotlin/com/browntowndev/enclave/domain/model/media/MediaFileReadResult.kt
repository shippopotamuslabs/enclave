package com.browntowndev.enclave.domain.model.media

/**
 * Typed result of reading a media file that may be encrypted at rest (ENC-356 slice C).
 *
 * [Locked] and [Corrupt] are fail-closed outcomes: no plaintext bytes are returned,
 * mirroring the locked-vault contract of the string envelope in
 * `CryptoAtRestEncryptionService.decryptString` (legacy plaintext is never served
 * while the vault is locked).
 */
sealed class MediaFileReadResult {
    data class Ok(
        val bytes: ByteArray,
        val wasLegacyPlaintext: Boolean,
    ) : MediaFileReadResult()

    data object NotFound : MediaFileReadResult()

    data object Locked : MediaFileReadResult()

    data class Corrupt(
        val message: String,
    ) : MediaFileReadResult()
}
