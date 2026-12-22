package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.util.sha256Hex
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ModelFileIntegrityVerifierImplTest {
    @TempDir
    lateinit var tempDir: File

    private val verifier = ModelFileIntegrityVerifierImpl()

    @Test
    fun `verifyFile accepts valid file matching size and sha256 case-insensitively`() {
        val bytes = "valid-model-weights".toByteArray()
        val file = File(tempDir, "model.gguf").apply { writeBytes(bytes) }
        val sha256 = bytes.sha256Hex().uppercase()

        assertDoesNotThrow {
            verifier.verifyFile(
                filePath = DownloadedModelPath(file.absolutePath),
                expectedSha256 = sha256,
                expectedSizeInBytes = bytes.size.toLong(),
            )
        }
    }

    @Test
    fun `verifyFile rejects missing blank tampered or size-mismatched files`() {
        val bytes = "valid-model-weights".toByteArray()
        val sha256 = bytes.sha256Hex()
        val missing = File(tempDir, "missing.gguf")
        val tampered = File(tempDir, "tampered.gguf").apply { writeBytes("tampered-model-weight".toByteArray()) }
        val mismatchedSize = File(tempDir, "short.gguf").apply { writeBytes(bytes) }

        assertThrows(SecurityException::class.java) {
            verifier.verifyFile(DownloadedModelPath(tampered.absolutePath), "", null)
        }
        assertThrows(SecurityException::class.java) {
            verifier.verifyFile(DownloadedModelPath(missing.absolutePath), sha256, null)
        }
        assertThrows(SecurityException::class.java) {
            verifier.verifyFile(DownloadedModelPath(tampered.absolutePath), sha256, bytes.size.toLong())
        }
        assertThrows(SecurityException::class.java) {
            verifier.verifyFile(DownloadedModelPath(mismatchedSize.absolutePath), sha256, bytes.size.toLong() + 1)
        }
    }
}
