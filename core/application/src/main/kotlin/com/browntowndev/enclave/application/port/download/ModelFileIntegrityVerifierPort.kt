package com.browntowndev.enclave.application.port.download

import java.io.File
import java.security.MessageDigest

/**
 * Verifies local model files on disk before passing file paths to native parsers (`llama.cpp`, LiteRT).
 */
interface ModelFileIntegrityVerifierPort {
    fun verifyFile(
        filePath: String,
        expectedSha256: String,
        expectedSizeInBytes: Long? = null,
    )
}

/**
 * Fail-closed SHA-256 and file-size verifier for native model files.
 */
object Sha256ModelFileIntegrityVerifier : ModelFileIntegrityVerifierPort {
    private const val BUFFER_BYTES = 64 * 1024

    override fun verifyFile(
        filePath: String,
        expectedSha256: String,
        expectedSizeInBytes: Long?,
    ) {
        val expectedHash = expectedSha256.trim().lowercase()
        if (expectedHash.isEmpty()) {
            fail("Missing expected SHA-256 digest for model file: $filePath")
        }
        val file = File(filePath)
        if (!file.exists() || !file.isFile) {
            fail("Model file is missing or not a regular file: $filePath")
        }
        if (expectedSizeInBytes != null && expectedSizeInBytes > 0L && file.length() != expectedSizeInBytes) {
            fail("Model file size mismatch for ${file.name}: expected=$expectedSizeInBytes actual=${file.length()}")
        }
        val actualHash = computeSha256(file)
        if (!actualHash.equals(expectedHash, ignoreCase = true)) {
            fail("Model file SHA-256 mismatch for ${file.name}")
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(BUFFER_BYTES).use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun fail(message: String): Nothing = throw SecurityException(message)
}
