package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.util.toLowercaseHex
import java.io.File
import java.security.MessageDigest

/**
 * Lowercase hex SHA-256 of this file's contents, streamed (ENC-921).
 *
 * This thin wrapper is duplicated in `:core:infrastructure:inference`
 * because there is no layering-legal single home for the `File` variant:
 * `:core:domain` and `:core:application` must not use `java.io.File`
 * (see `CoreArchitectureKonsistTest`), and the data and inference
 * infrastructure modules have no dependency edge between them. The
 * hex-encoding primitive stays single-homed in
 * `domain.util.toLowercaseHex`; only this streaming loop is duplicated.
 */
fun File.sha256Hex(): String = hashWith { MessageDigest.getInstance("SHA-256") }.toLowercaseHex()

/**
 * Raw streamed digest of this file's contents from a fresh [MessageDigest]
 * per call (ENC-921). Single streaming loop shared by SHA-256 hex here and
 * MD5 Base64 in [HashingService]; callers keep their own output encoding.
 * A supplier (not an instance) keeps each call on a pristine digest.
 */
internal fun File.hashWith(digestSupplier: () -> MessageDigest): ByteArray {
    val digest = digestSupplier()
    inputStream().buffered().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest()
}
