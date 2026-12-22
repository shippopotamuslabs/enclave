package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fail-closed [ModelFileIntegrityVerifierPort] backed by the shared
 * streamed `File.sha256Hex()` loop.
 */
@Singleton
class ModelFileIntegrityVerifierImpl
    @Inject
    constructor() : ModelFileIntegrityVerifierPort {
        override fun verifyFile(
            filePath: DownloadedModelPath,
            expectedSha256: String,
            expectedSizeInBytes: Long?,
        ) {
            val expectedHash = expectedSha256.trim().lowercase()
            if (expectedHash.isEmpty()) {
                fail("Missing expected SHA-256 digest for model file: ${filePath.raw}")
            }
            val file = File(filePath.raw)
            if (!file.exists() || !file.isFile) {
                fail("Model file is missing or not a regular file: ${filePath.raw}")
            }
            if (expectedSizeInBytes != null && expectedSizeInBytes > 0L && file.length() != expectedSizeInBytes) {
                fail("Model file size mismatch for ${file.name}: expected=$expectedSizeInBytes actual=${file.length()}")
            }
            val actualHash =
                try {
                    file.sha256Hex()
                } catch (e: Exception) {
                    throw SecurityException("Unable to hash model file ${file.name}", e)
                }
            if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                fail("Model file SHA-256 mismatch for ${file.name}")
            }
        }

        private fun fail(message: String): Nothing = throw SecurityException(message)
    }
