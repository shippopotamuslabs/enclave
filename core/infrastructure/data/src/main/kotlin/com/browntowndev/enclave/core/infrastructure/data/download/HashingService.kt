package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.HashingPort
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [HashingPort] impl: path-based hashing for the download verifiers.
 *
 * Kept alongside the lower-level `File.sha256Hex()` extension (used directly
 * by callers already holding a `File`, e.g. the QNN pack store/installer):
 * the port is the injectable seam the verifier callers and their tests
 * script, and it alone owns the MD5-Base64 encoding. Both paths stream
 * through the one [hashWith] loop in this module.
 */
@Singleton
class HashingService
    @Inject
    constructor() : HashingPort {
        override fun calculateMd5(filePath: String): String {
            val raw = File(filePath).hashWith { MessageDigest.getInstance("MD5") }
            // Use java.util.Base64 (NO_WRAP equivalent)
            return Base64.getEncoder().encodeToString(raw)
        }

        // Hex encoding matches what HuggingFace provides for SHA-256.
        override fun calculateSha256(filePath: String): String = File(filePath).sha256Hex()
    }
