package com.browntowndev.enclave.application.port.security

/**
 * Shared [CryptoManagerPort] behaviors implemented once for the real
 * manager and every hand-written fake: AAD-then-legacy decrypt dual-reads.
 */

/**
 * Decrypts trying [aad] first (bound format), then legacy null AAD.
 * Existing stored data encrypted before AAD binding stays readable; new data bound to
 * [aad] fails under a wrong context and under null.
 */
fun CryptoManagerPort.decryptLegacyFallback(
    ciphertext: ByteArray,
    aad: ByteArray,
): Result<String> =
    decrypt(ciphertext, aad).recoverCatching { decrypt(ciphertext, null).getOrThrow() }

/** Byte-form of [decryptLegacyFallback] for cloud Storage blobs. */
fun CryptoManagerPort.decryptBytesLegacyFallback(
    ciphertext: ByteArray,
    aad: ByteArray,
): Result<ByteArray> =
    decryptBytes(ciphertext, aad).recoverCatching { decryptBytes(ciphertext, null).getOrThrow() }
