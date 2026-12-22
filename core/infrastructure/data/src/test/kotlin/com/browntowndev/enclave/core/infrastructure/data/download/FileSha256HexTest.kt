package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.util.toLowercaseHex
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.MessageDigest
import java.util.Base64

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
    fun `hashWith MD5 matches the standard empty digest`() {
        val file = File(tempDir, "empty-md5.bin").apply { writeBytes(ByteArray(0)) }
        assertEquals(
            "d41d8cd98f00b204e9800998ecf8427e",
            file.hashWith { MessageDigest.getInstance("MD5") }.toLowercaseHex(),
        )
    }

    @Test
    fun `hashWith MD5 matches the abc vector`() {
        val file = File(tempDir, "abc-md5.bin").apply { writeBytes("abc".toByteArray(Charsets.UTF_8)) }
        assertEquals(
            "900150983cd24fb0d6963f7d28e17f72",
            file.hashWith { MessageDigest.getInstance("MD5") }.toLowercaseHex(),
        )
    }

    @Test
    fun `hashWith SHA-256 raw bytes match sha256Hex`() {
        val file = File(tempDir, "abc-sha.bin").apply { writeBytes("abc".toByteArray(Charsets.UTF_8)) }
        assertEquals(
            file.sha256Hex(),
            file.hashWith { MessageDigest.getInstance("SHA-256") }.toLowercaseHex(),
        )
    }

    @Test
    fun `hashWith MD5 Base64 matches the hello world vector`() {
        val file = File(tempDir, "hello-md5.bin").apply { writeBytes("hello world".toByteArray(Charsets.UTF_8)) }
        val raw = file.hashWith { MessageDigest.getInstance("MD5") }
        assertEquals("XrY7u+Ae7tCTyyK7j1rNww==", Base64.getEncoder().encodeToString(raw))
    }

    @Test
    fun `hashWith MD5 Base64 matches the empty vector`() {
        val file = File(tempDir, "empty-md5-b64.bin").apply { writeBytes(ByteArray(0)) }
        val raw = file.hashWith { MessageDigest.getInstance("MD5") }
        assertEquals("1B2M2Y8AsgTpgAmY7PhCfg==", Base64.getEncoder().encodeToString(raw))
    }

    @Test
    fun `file contents hash matches the string vector`() {
        val file = File(tempDir, "abc.bin").apply { writeBytes("abc".toByteArray(Charsets.UTF_8)) }
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            file.sha256Hex(),
        )
    }
}
