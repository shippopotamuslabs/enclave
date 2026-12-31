package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class UnlockVaultUseCaseTest {
    private lateinit var cryptoManager: FakeCryptoManager
    private lateinit var useCase: UnlockVaultUseCase

    @BeforeEach
    fun setup() {
        cryptoManager = FakeCryptoManager()
        useCase = UnlockVaultUseCase(cryptoManager)
    }

    @Test
    fun `returns failure and does not cache key when KEK derivation fails`() =
        runTest {
            cryptoManager.deriveKekResult = Result.failure(IllegalStateException("derive failure"))

            val result = useCase("password", ByteArray(16), wrappedDekStub())

            assertTrue(result.isFailure)
            assertFalse(cryptoManager.dekCached)
            assertFalse(cryptoManager.decryptCalled)
        }

    @Test
    fun `returns failure and does not cache key when DEK unwrap fails (wrong password)`() =
        runTest {
            cryptoManager.unwrapResult = Result.failure(javax.crypto.AEADBadTagException("bad tag"))

            val result = useCase("wrongpass", ByteArray(16), wrappedDekStub())

            assertTrue(result.isFailure)
            assertFalse(cryptoManager.dekCached)
            assertFalse(cryptoManager.decryptCalled)
        }

    @Test
    fun `returns failure and clears key when caching DEK fails`() =
        runTest {
            cryptoManager.cacheDekResult = Result.failure(IllegalStateException("cache failure"))

            val result = useCase("password", ByteArray(16), wrappedDekStub())

            assertTrue(result.isFailure)
            assertFalse(cryptoManager.dekCached)
            assertFalse(cryptoManager.decryptCalled)
        }

    /**
     * Covers the former empty-list, null-key, and ENC-557 marker-skip invariants (ENC-1346):
     * unlock no longer reads credentials or calls decrypt at all; it only unwraps and caches the DEK.
     */
    @Test
    fun `caches DEK and returns success without decrypting credentials`() =
        runTest {
            val result = useCase("password", ByteArray(16), wrappedDekStub())

            assertTrue(result.isSuccess)
            assertTrue(cryptoManager.dekCached)
            assertFalse(cryptoManager.decryptCalled)
        }

    private fun wrappedDekStub(): ByteArray = ByteArray(60)

    private class FakeCryptoManager : CryptoManagerPort {
        var deriveKekResult: Result<ByteArray> = Result.success(ByteArray(32))
        var unwrapResult: Result<ByteArray> = Result.success(ByteArray(32))
        var cacheDekResult: Result<Unit> = Result.success(Unit)
        var dekCached = false
        var decryptCalled = false

        override fun deriveKek(
            password: String,
            salt: ByteArray,
            iterations: Int,
        ): Result<ByteArray> = deriveKekResult

        override fun generateDek(size: Int): ByteArray = ByteArray(size)

        override fun wrapDek(
            dek: ByteArray,
            kek: ByteArray,
        ): Result<ByteArray> = Result.success(dek)

        override fun unwrapDek(
            wrapped: ByteArray,
            kek: ByteArray,
        ): Result<ByteArray> = unwrapResult

        override fun cacheDek(dek: ByteArray): Result<Unit> {
            cacheDekResult.onSuccess { dekCached = true }
            return cacheDekResult
        }

        override fun getCachedDek(): ByteArray? = if (dekCached) ByteArray(32) else null

        override fun clearKey() {
            dekCached = false
        }

        override fun hasCachedKey(): Boolean = dekCached

        override val isVaultUnlocked: StateFlow<Boolean> get() = error("not used")

        override fun encrypt(
            plaintext: String,
            aad: ByteArray?,
        ): Result<ByteArray> = error("not used")

        override fun encryptBytes(
            data: ByteArray,
            aad: ByteArray?,
        ): Result<ByteArray> = error("not used")

        override fun decrypt(
            ciphertext: ByteArray,
            aad: ByteArray?,
        ): Result<String> {
            decryptCalled = true
            return Result.success("decrypted")
        }

        override fun decryptBytes(
            ciphertext: ByteArray,
            aad: ByteArray?,
        ): Result<ByteArray> = error("not used")

        override fun generateSalt(): ByteArray = ByteArray(16)

        override fun encodeBase64(data: ByteArray): String = error("not used")

        override fun decodeBase64(base64: String): ByteArray = error("not used")

        override fun generateRandomKey(size: Int): ByteArray = error("not used")

        override fun generateRandomIv(size: Int): ByteArray = error("not used")

        override fun encryptWithKey(
            data: ByteArray,
            key: ByteArray,
            iv: ByteArray,
        ): Result<ByteArray> = error("not used")

        override fun decryptWithKey(
            ciphertext: ByteArray,
            key: ByteArray,
            iv: ByteArray,
        ): Result<ByteArray> = error("not used")

        override fun hmacSha256(
            key: ByteArray,
            data: ByteArray,
        ): Result<ByteArray> = Result.success(ByteArray(0))
    }
}
