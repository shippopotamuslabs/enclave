package com.browntowndev.enclave.application.port.security

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Shared [CryptoManagerPort] behaviors (ENC-356 slice D) implemented once for the real
 * manager and every hand-written fake: versioned salt parsing/encoding, cross-generation
 * DEK unwrap fallback, DEK-keyed HMAC, and AAD-then-legacy decrypt dual-reads.
 */

/** Parses a persisted salt string; bare legacy Base64 salts parse at the legacy count. */
fun CryptoManagerPort.parseSalt(saltBase64: String): ParsedVaultSalt {
    if (saltBase64.startsWith(SALT_PREFIX)) {
        val parts = saltBase64.split(":", limit = 3)
        val iterations = parts.getOrNull(1)?.toIntOrNull()
        if (iterations != null && iterations > 0 && parts.size == 3) {
            return ParsedVaultSalt(decodeBase64(parts[2]), iterations)
        }
    }
    return ParsedVaultSalt(decodeBase64(saltBase64), CryptoManagerPort.LEGACY_KDF_ITERATIONS)
}

/** Encodes [salt] with its iteration count as `v2:<iterations>:<base64>` for storage. */
fun CryptoManagerPort.encodeSalt(
    salt: ByteArray,
    iterations: Int = CryptoManagerPort.CURRENT_KDF_ITERATIONS,
): String = "$SALT_PREFIX$iterations:${encodeBase64(salt)}"

/**
 * Unwraps a DEK trying the stored iteration count first, then the other known generation,
 * so a crash between rewrap writes (new blob with old salt string, or new salt string with
 * old blob, same salt bytes either way) still unlocks. Returns the DEK paired with the
 * iteration count that worked. Callers must only persist a rewrap after this succeeds.
 */
fun CryptoManagerPort.unwrapDekWithFallback(
    password: String,
    salt: ByteArray,
    storedIterations: Int,
    wrapped: ByteArray,
): Result<Pair<ByteArray, Int>> {
    val candidates = listOf(storedIterations, CryptoManagerPort.LEGACY_KDF_ITERATIONS, CryptoManagerPort.CURRENT_KDF_ITERATIONS).distinct()
    val outcome =
        candidates.firstNotNullOfOrNull { iterations ->
            val kek = deriveKek(password, salt, iterations).getOrNull() ?: return@firstNotNullOfOrNull null
            unwrapDek(wrapped, kek).getOrNull()?.let { dek -> dek to iterations }
        }
    return outcome?.let { Result.success(it) }
        ?: Result.failure(IllegalStateException("Unable to unwrap DEK"))
}

/** Computes HMAC-SHA256 of [data] under [key]. Used for DEK-keyed credential signatures. */
fun CryptoManagerPort.hmacSha256(
    key: ByteArray,
    data: ByteArray,
): Result<ByteArray> =
    try {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        Result.success(mac.doFinal(data))
    } catch (e: Exception) {
        Result.failure(e)
    }

/**
 * Decrypts trying [aad] first (ENC-356 slice D bound format), then legacy null AAD.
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

private const val SALT_PREFIX = "v2:"
