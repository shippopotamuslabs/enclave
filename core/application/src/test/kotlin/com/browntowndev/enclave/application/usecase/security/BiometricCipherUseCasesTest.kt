package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.BiometricCipherHandle
import com.browntowndev.enclave.core.testing.FakeBiometricCipherPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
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
