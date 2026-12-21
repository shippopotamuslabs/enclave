package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.util.toLowercaseHex
import java.io.File
import java.security.MessageDigest

/**
 * Lowercase hex SHA-256 of this file's contents, streamed (ENC-921).
 *
 * This thin wrapper is duplicated in `:core:infrastructure:data`
 * because there is no layering-legal single home for the `File`
 * variant: `:core:domain` and `:core:application` must not use
 * `java.io.File` (see `CoreArchitectureKonsistTest`), and the data
 * and inference infrastructure modules have no dependency edge
 * between them. The hex-encoding primitive stays single-homed in
 * `domain.util.toLowercaseHex`; only this streaming loop is duplicated.
 */
fun File.sha256Hex(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().toLowercaseHex()
}

/** First 16 hex chars of this file's streamed SHA-256 (diagnostics correlation ids). */
fun File.shortSha256Hex(): String = sha256Hex().take(16)
