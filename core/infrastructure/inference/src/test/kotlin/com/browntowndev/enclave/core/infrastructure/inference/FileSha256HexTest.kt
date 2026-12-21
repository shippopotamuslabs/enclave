package com.browntowndev.enclave.core.infrastructure.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Spec vectors for the ENC-921 shared file SHA-256 helper. */
class FileSha256HexTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun `empty file hashes to the standard empty digest`() {
        val file = File(tempDir, "empty.bin").apply { writeBytes(ByteArray(0)) }
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            file.sha256Hex(),
        )
    }

    @Test
    fun `file contents hash matches the string vector`() {
        val file = File(tempDir, "abc.bin").apply { writeBytes("abc".toByteArray(Charsets.UTF_8)) }
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            file.sha256Hex(),
        )
    }

    @Test
    fun `short file hash is the first 16 hex chars of the full digest`() {
        val empty = File(tempDir, "empty-short.bin").apply { writeBytes(ByteArray(0)) }
        assertEquals("e3b0c44298fc1c14", empty.shortSha256Hex())
        val abc = File(tempDir, "abc-short.bin").apply { writeBytes("abc".toByteArray(Charsets.UTF_8)) }
        assertEquals("ba7816bf8f01cfea", abc.shortSha256Hex())
    }
}
