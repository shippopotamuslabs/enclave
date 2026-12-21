package com.browntowndev.enclave.application.port.download

/**
 * Path-based file hashing for download verification.
 *
 * Retained as the injectable seam for the verifier/scanner callers (and the
 * tests that script hash results through it) rather than collapsed into the
 * infrastructure `File.sha256Hex()` extension: it takes paths, not `File`
 * (`:core:application` must not use `java.io.File`), and it owns the
 * MD5-Base64 encoding alongside SHA-256 hex. Callers already holding a
 * `File` in infrastructure may use the extension directly; both delegate
 * to the same streamed digest loop in `:core:infrastructure:data`.
 */
interface HashingPort {
    fun calculateMd5(filePath: String): String

    fun calculateSha256(filePath: String): String
}
