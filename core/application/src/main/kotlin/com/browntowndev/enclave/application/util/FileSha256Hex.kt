package com.browntowndev.enclave.application.util

import com.browntowndev.enclave.domain.util.toLowercaseHex
import java.io.File
import java.security.MessageDigest

/**
 * Lowercase hex SHA-256 of this file's contents, streamed (ENC-921).
 *
 * The `File` variant lives here, not in `:core:domain` (which must not
 * leak `java.io.File`), because `:core:application` is the lowest module
 * shared by every file-hashing caller (the data and inference
 * infrastructure modules). The pure string/byte variants live in
 * `domain.util.Sha256Hex`.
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
