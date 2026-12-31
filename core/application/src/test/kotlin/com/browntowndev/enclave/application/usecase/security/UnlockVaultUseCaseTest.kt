package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class UnlockVaultUseCaseTest {
    private lateinit var cryptoManager: FakeCryptoManagerPort
    private lateinit var useCase: UnlockVaultUseCase

    @BeforeEach
    fun setup() {
        cryptoManager = FakeCryptoManagerPort()
        useCase = UnlockVaultUseCase(cryptoManager)
    }

    @Test
    fun `returns failure and does not cache key when KEK derivation fails`() =
        runTest {
            cryptoManager.deriveKekResult = Result.failure(IllegalStateException("derive failure"))

            val result = useCase("password", ByteArray(16), wrappedDekStub())

            assertTrue(result.isFailure)
            assertFalse(cryptoManager.hasCachedKey())
            assertTrue(cryptoManager.decryptCalls.isEmpty())
        }

    @Test
    fun `returns failure and does not cache key when DEK unwrap fails (wrong password)`() =
        runTest {
            cryptoManager.unwrapDekResult = Result.failure(javax.crypto.AEADBadTagException("bad tag"))

            val result = useCase("wrongpass", ByteArray(16), wrappedDekStub())

            assertTrue(result.isFailure)
            assertFalse(cryptoManager.hasCachedKey())
            assertTrue(cryptoManager.decryptCalls.isEmpty())
        }

    @Test
    fun `returns failure and clears key when caching DEK fails`() =
        runTest {
            cryptoManager.hasCachedKeyValue = true
            cryptoManager.cachedDekValue = ByteArray(32)
            cryptoManager.cacheDekResult = Result.failure(IllegalStateException("cache failure"))

            val result = useCase("password", ByteArray(16), wrappedDekStub())

            assertTrue(result.isFailure)
            assertFalse(cryptoManager.hasCachedKey())
            assertTrue(cryptoManager.decryptCalls.isEmpty())
        }

    @Test
    fun `caches DEK and returns success without decrypting credentials`() =
        runTest {
            val result = useCase("password", ByteArray(16), wrappedDekStub())

            assertTrue(result.isSuccess)
            assertTrue(cryptoManager.hasCachedKey())
            assertTrue(cryptoManager.decryptCalls.isEmpty())
        }

    private fun wrappedDekStub(): ByteArray = ByteArray(60)
}
