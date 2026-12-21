package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Spec vectors for the ENC-921 shared SHA-256 hex home (standard FIPS 180-4 examples). */
class Sha256HexTest {
    @Test
    fun `empty string hashes to the standard empty digest`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            "".sha256Hex(),
        )
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            ByteArray(0).sha256Hex(),
        )
    }

    @Test
    fun `abc hashes to the standard digest for string and bytes`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            "abc".sha256Hex(),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            "abc".toByteArray(Charsets.UTF_8).sha256Hex(),
        )
    }

    @Test
    fun `string hashing is UTF-8`() {
        assertEquals(
            "3c48591d8d098a4538f5e013dfcf406e948eac4d3277b10bf614e295d6068179",
            "héllo".sha256Hex(),
        )
    }

    @Test
    fun `short variants are the first 16 hex chars of the full digest`() {
        // Independently computed (FIPS 180-4 vectors truncated to 16 chars).
        assertEquals("e3b0c44298fc1c14", "".shortSha256Hex())
        assertEquals("e3b0c44298fc1c14", ByteArray(0).shortSha256Hex())
        assertEquals("ba7816bf8f01cfea", "abc".shortSha256Hex())
        assertEquals("ba7816bf8f01cfea", "abc".toByteArray(Charsets.UTF_8).shortSha256Hex())
        assertEquals("3c48591d8d098a45", "héllo".shortSha256Hex())
    }

    @Test
    fun `toLowercaseHex formats negative and small bytes as two unsigned digits`() {
        assertEquals(
            "ff800500",
            byteArrayOf(0xFF.toByte(), 0x80.toByte(), 0x05, 0x00).toLowercaseHex(),
        )
        assertEquals("", ByteArray(0).toLowercaseHex())
    }
}
