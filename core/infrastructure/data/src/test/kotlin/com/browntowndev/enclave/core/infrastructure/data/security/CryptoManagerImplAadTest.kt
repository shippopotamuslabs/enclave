package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.application.port.security.decryptBytesLegacyFallback
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.application.port.security.hmacSha256
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoManagerImpl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Arrays

class CryptoManagerImplAadTest {
    private lateinit var crypto: CryptoManagerImpl

    @BeforeEach
    fun setUp() {
        crypto = CryptoManagerImpl()
        val dek = crypto.generateDek()
        crypto.cacheDek(dek).getOrThrow()
    }

    // T1: round-trip with matching AAD succeeds
    @Test
    fun encrypt_decryptWithMatchingAad_returnsOriginalPlaintext() {
        val plaintext = "secret"
        val aadA = "row|field|1".toByteArray(Charsets.UTF_8)

        val ciphertext = crypto.encrypt(plaintext, aadA).getOrThrow()
        val decrypted = crypto.decrypt(ciphertext, aadA).getOrThrow()

        assertEquals(plaintext, decrypted)
    }

    // T2: decrypt with wrong AAD fails the Result
    @Test
    fun encrypt_decryptWithWrongAad_returnsFailure() {
        val plaintext = "same"
        val aadA = "row|field|1".toByteArray(Charsets.UTF_8)
        val aadB = "row|field|2".toByteArray(Charsets.UTF_8)

        val ciphertext = crypto.encrypt(plaintext, aadA).getOrThrow()
        val result = crypto.decrypt(ciphertext, aadB)

        assertTrue(result.isFailure)
    }

    // ENC-356 slice D: pre-upgrade null-AAD ciphertext still decrypts through the
    // dual-read helper used by the credential, verification, and api_keys readers.
    @Test
    fun legacyNullAadCiphertext_decryptsViaLegacyFallback() {
        val aad = "ApiCredentialsEntity|encryptedApiKey|cred-1".toByteArray(Charsets.UTF_8)
        val legacyCiphertext = crypto.encrypt("sk-legacy").getOrThrow()

        val decrypted = crypto.decryptLegacyFallback(legacyCiphertext, aad).getOrThrow()

        assertEquals("sk-legacy", decrypted)
    }

    // ENC-356 slice D: new AAD-bound ciphertext fails under null AAD and under a wrong
    // context, including through the dual-read helper (its null retry must also fail).
    @Test
    fun aadBoundCiphertext_failsWithNullAndWrongAad() {
        val aad = "row|field|1".toByteArray(Charsets.UTF_8)
        val wrongAad = "row|field|2".toByteArray(Charsets.UTF_8)
        val ciphertext = crypto.encrypt("bound", aad).getOrThrow()

        assertTrue(crypto.decrypt(ciphertext).isFailure)
        assertTrue(crypto.decryptLegacyFallback(ciphertext, wrongAad).isFailure)
        assertEquals("bound", crypto.decryptLegacyFallback(ciphertext, aad).getOrThrow())
    }

    // ENC-356 slice D: legacy Storage blobs (null AAD) still decrypt; bound blobs fail
    // when the media context does not match.
    @Test
    fun legacyNullAadBytes_decryptViaBytesLegacyFallback_boundBytesFailWithoutContext() {
        val aad = "StudioMediaEntity|cloudBlob|media-1".toByteArray(Charsets.UTF_8)
        val plaintext = byteArrayOf(1, 2, 3, 4, 5)
        val legacy = crypto.encryptBytes(plaintext).getOrThrow()
        assertTrue(plaintext.contentEquals(crypto.decryptBytesLegacyFallback(legacy, aad).getOrThrow()))

        val bound = crypto.encryptBytes(plaintext, aad).getOrThrow()
        assertTrue(crypto.decryptBytes(bound).isFailure)
        assertTrue(crypto.decryptBytesLegacyFallback(bound, "StudioMediaEntity|cloudBlob|other".toByteArray()).isFailure)
        assertTrue(plaintext.contentEquals(crypto.decryptBytesLegacyFallback(bound, aad).getOrThrow()))
    }

    // M1: Distinct ciphertexts for same plaintext when only entityId in AAD changes
    @Test
    fun encrypt_sameTextDifferentAad_producesDifferentCiphertexts() {
        val plaintext = "payload"
        val aad1 = "e|f|1".toByteArray(Charsets.UTF_8)
        val aad2 = "e|f|2".toByteArray(Charsets.UTF_8)

        val c1 = crypto.encrypt(plaintext, aad1).getOrThrow()
        val c2 = crypto.encrypt(plaintext, aad2).getOrThrow()

        assertFalse(Arrays.equals(c1, c2))
    }

    // Characterization (ENC-1025): DEK-keyed HMAC-SHA256 matches RFC 4231 test
    // case 1 (key = 20 bytes of 0x0b, data = "Hi There").
    @Test
    fun hmacSha256_matchesRfc4231TestCase1() {
        val key = ByteArray(20) { 0x0b.toByte() }
        val data = "Hi There".toByteArray(Charsets.UTF_8)
        val expected =
            java.util.HexFormat
                .of()
                .parseHex("b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7")

        val result = crypto.hmacSha256(key, data).getOrThrow()

        assertTrue(result.contentEquals(expected))
    }

    // Characterization (ENC-1025): an empty key cannot build a MAC and surfaces
    // as a failed Result carrying the cause, not a thrown exception.
    @Test
    fun hmacSha256_emptyKey_returnsFailure() {
        val result = crypto.hmacSha256(ByteArray(0), byteArrayOf(1, 2, 3))

        assertTrue(result.isFailure)
    }
}
