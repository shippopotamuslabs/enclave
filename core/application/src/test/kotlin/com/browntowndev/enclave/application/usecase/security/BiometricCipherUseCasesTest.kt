package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.BiometricCipherHandle
import com.browntowndev.enclave.core.testing.FakeBiometricCipherPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Characterization for the biometric cipher use cases (ENC-1025): each use
 * case forwards the vault DEK alias, passes the authenticated handle through
 * by identity, and propagates the port result (including null) unchanged.
 */
class BiometricCipherUseCasesTest {
    private lateinit var port: FakeBiometricCipherPort

    @BeforeEach
    fun setup() {
        port = FakeBiometricCipherPort()
    }

    @Test
    fun getEncryptCipher_returnsPortHandleForVaultAlias() {
        val handle = BiometricCipherHandle("encrypt-token")
        port.encryptCipherHandle = handle

        val result = GetBiometricEncryptCipherUseCase(port)()

        assertSame(handle, result)
        assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), port.encryptKeyCalls)
    }

    @Test
    fun getEncryptCipher_propagatesNull() {
        port.encryptCipherHandle = null

        val result = GetBiometricEncryptCipherUseCase(port)()

        assertNull(result)
        assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), port.encryptKeyCalls)
    }

    @Test
    fun getDecryptCipher_returnsPortHandleForVaultAlias() {
        val handle = BiometricCipherHandle("decrypt-token")
        port.decryptCipherHandle = handle

        val result = GetBiometricDecryptCipherUseCase(port)()

        assertSame(handle, result)
        assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), port.decryptKeyCalls)
    }

    @Test
    fun getDecryptCipher_propagatesNull() {
        port.decryptCipherHandle = null

        val result = GetBiometricDecryptCipherUseCase(port)()

        assertNull(result)
        assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), port.decryptKeyCalls)
    }

    @Test
    fun storeBiometricDek_forwardsAliasDekAndHandleIdentity() =
        runTest {
            val dek = ByteArray(32) { 0x42.toByte() }
            val handle = BiometricCipherHandle("encrypt-token")
            port.storeResult = Result.success(Unit)

            val result = StoreBiometricDekUseCase(port)(dek, handle)

            assertTrue(result.isSuccess)
            assertEquals(1, port.storeBytesCalls.size)
            val (key, storedDek, storedHandle) = port.storeBytesCalls.single()
            assertEquals(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY, key)
            assertTrue(storedDek.contentEquals(dek))
            assertSame(handle, storedHandle)
        }

    @Test
    fun storeBiometricDek_propagatesPortFailure() =
        runTest {
            val dek = ByteArray(32) { 0x42.toByte() }
            val handle = BiometricCipherHandle("encrypt-token")
            val failure = IllegalStateException("store failed")
            port.storeResult = Result.failure(failure)

            val result = StoreBiometricDekUseCase(port)(dek, handle)

            assertTrue(result.isFailure)
            assertSame(failure, result.exceptionOrNull())
        }

    @Test
    fun decryptBiometricDek_forwardsAliasAndHandleIdentity() {
        val dek = ByteArray(32) { 0x55.toByte() }
        val handle = BiometricCipherHandle("decrypt-token")
        port.decryptResult = dek

        val result = DecryptBiometricDekUseCase(port)(handle)

        assertTrue(result.contentEquals(dek))
        assertEquals(1, port.decryptCalls.size)
        val (key, usedHandle) = port.decryptCalls.single()
        assertEquals(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY, key)
        assertSame(handle, usedHandle)
    }

    @Test
    fun decryptBiometricDek_propagatesNull() {
        val handle = BiometricCipherHandle("decrypt-token")
        port.decryptResult = null

        val result = DecryptBiometricDekUseCase(port)(handle)

        assertNull(result)
        assertEquals(
            listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY to handle),
            port.decryptCalls,
        )
    }
}
