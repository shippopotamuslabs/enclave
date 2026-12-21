package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.HashingPort
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.MessageDigest

class ModelFileIntegrityVerifierImplTest {
    @TempDir
    lateinit var tempDir: File

    private val realHashingPort =
        object : HashingPort {
            override fun calculateMd5(filePath: String): String = ""

            override fun calculateSha256(filePath: String): String =
                MessageDigest
                    .getInstance("SHA-256")
                    .digest(File(filePath).readBytes())
                    .joinToString("") { "%02x".format(it) }
        }

    private val verifier = ModelFileIntegrityVerifierImpl(realHashingPort)

    @Test
    fun `verifyFile accepts valid file matching size and sha256 case-insensitively`() {
        val bytes = "valid-model-weights".toByteArray()
        val file = File(tempDir, "model.gguf").apply { writeBytes(bytes) }
        val sha256 = sha256Hex(bytes).uppercase()

        assertDoesNotThrow {
            verifier.verifyFile(
                filePath = file.absolutePath,
                expectedSha256 = sha256,
                expectedSizeInBytes = bytes.size.toLong(),
            )
        }
    }

    @Test
    fun `verifyFile rejects missing blank tampered or size-mismatched files`() {
        val bytes = "valid-model-weights".toByteArray()
        val sha256 = sha256Hex(bytes)
        val missing = File(tempDir, "missing.gguf")
        val tampered = File(tempDir, "tampered.gguf").apply { writeBytes("tampered-model-weight".toByteArray()) }
        val mismatchedSize = File(tempDir, "short.gguf").apply { writeBytes(bytes) }

        assertThrows(SecurityException::class.java) {
            verifier.verifyFile(tampered.absolutePath, "", null)
        }
        assertThrows(SecurityException::class.java) {
            verifier.verifyFile(missing.absolutePath, sha256, null)
        }
        assertThrows(SecurityException::class.java) {
            verifier.verifyFile(tampered.absolutePath, sha256, bytes.size.toLong())
        }
        assertThrows(SecurityException::class.java) {
            verifier.verifyFile(mismatchedSize.absolutePath, sha256, bytes.size.toLong() + 1)
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
