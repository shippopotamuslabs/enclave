package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.BiometricCipherPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import javax.crypto.Cipher

/**
 * Characterization for the biometric cipher use cases (ENC-1025): each use
 * case forwards the vault DEK alias, passes the authenticated cipher through
 * by identity, and propagates the port result (including null) unchanged.
 */
class BiometricCipherUseCasesTest {
    private lateinit var port: RecordingBiometricCipherPort

    @BeforeEach
    fun setup() {
        port = RecordingBiometricCipherPort()
    }

    @Test
    fun getEncryptCipher_returnsPortCipherForVaultAlias() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        port.encryptCipher = cipher

        val result = GetBiometricEncryptCipherUseCase(port)()

        assertSame(cipher, result)
        assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), port.encryptKeys)
    }

    @Test
    fun getEncryptCipher_propagatesNull() {
        port.encryptCipher = null

        val result = GetBiometricEncryptCipherUseCase(port)()

        assertNull(result)
        assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), port.encryptKeys)
    }

    @Test
    fun getDecryptCipher_returnsPortCipherForVaultAlias() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        port.decryptCipher = cipher

        val result = GetBiometricDecryptCipherUseCase(port)()

        assertSame(cipher, result)
        assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), port.decryptKeys)
    }

    @Test
    fun getDecryptCipher_propagatesNull() {
        port.decryptCipher = null

        val result = GetBiometricDecryptCipherUseCase(port)()

        assertNull(result)
        assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), port.decryptKeys)
    }

    @Test
    fun storeBiometricDek_forwardsAliasDekAndCipherIdentity() =
        runTest {
            val dek = ByteArray(32) { 0x42.toByte() }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            port.storeResult = Result.success(Unit)

            val result = StoreBiometricDekUseCase(port)(dek, cipher)

            assertTrue(result.isSuccess)
            assertEquals(1, port.storeCalls.size)
            val (key, storedDek, storedCipher) = port.storeCalls.single()
            assertEquals(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY, key)
            assertTrue(storedDek.contentEquals(dek))
            assertSame(cipher, storedCipher)
        }

    @Test
    fun storeBiometricDek_propagatesPortFailure() =
        runTest {
            val dek = ByteArray(32) { 0x42.toByte() }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val failure = IllegalStateException("store failed")
            port.storeResult = Result.failure(failure)

            val result = StoreBiometricDekUseCase(port)(dek, cipher)

            assertTrue(result.isFailure)
            assertSame(failure, result.exceptionOrNull())
        }

    @Test
    fun decryptBiometricDek_forwardsAliasAndCipherIdentity() {
        val dek = ByteArray(32) { 0x55.toByte() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        port.decryptResult = dek

        val result = DecryptBiometricDekUseCase(port)(cipher)

        assertTrue(result.contentEquals(dek))
        assertEquals(1, port.decryptCalls.size)
        val (key, usedCipher) = port.decryptCalls.single()
        assertEquals(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY, key)
        assertSame(cipher, usedCipher)
    }

    @Test
    fun decryptBiometricDek_propagatesNull() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        port.decryptResult = null

        val result = DecryptBiometricDekUseCase(port)(cipher)

        assertNull(result)
        assertEquals(
            listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY to cipher),
            port.decryptCalls,
        )
    }

    private class RecordingBiometricCipherPort : BiometricCipherPort {
        var encryptCipher: Cipher? = null
        var decryptCipher: Cipher? = null
        var storeResult: Result<Unit> = Result.success(Unit)
        var decryptResult: ByteArray? = null
        val encryptKeys = mutableListOf<String>()
        val decryptKeys = mutableListOf<String>()
        val storeCalls = mutableListOf<Triple<String, ByteArray, Cipher>>()
        val decryptCalls = mutableListOf<Pair<String, Cipher>>()

        override fun getEncryptCipher(key: String): Cipher? {
            encryptKeys += key
            return encryptCipher
        }

        override fun getDecryptCipher(key: String): Cipher? {
            decryptKeys += key
            return decryptCipher
        }

        override suspend fun storeSecureBytesWithCipher(
            key: String,
            value: ByteArray,
            cipher: Cipher,
        ): Result<Unit> {
            storeCalls += Triple(key, value, cipher)
            return storeResult
        }

        override fun decryptBytesWithCipher(
            key: String,
            cipher: Cipher,
        ): ByteArray? {
            decryptCalls += key to cipher
            return decryptResult
        }
    }
}
