package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

/** Recording [UnlockVaultUseCase] fake (ENC-28): captures (password, salt, wrappedDek) per call. */
private class FakeUnlockVaultUseCase(
    cryptoManager: FakeCryptoManagerPort,
) : UnlockVaultUseCase(cryptoManager, FakeApiModelPort(), FakeApiKeyProvider()) {
    data class UnlockCall(
        val password: String,
        val salt: ByteArray,
        val wrappedDek: ByteArray,
    )

    val calls = mutableListOf<UnlockCall>()
    var result: Result<Unit> = Result.success(Unit)
    var throwable: Throwable? = null

    override suspend fun invoke(
        password: String,
        salt: ByteArray,
        wrappedDek: ByteArray,
        kdfIterations: Int,
    ): Result<Unit> {
        calls += UnlockCall(password, salt, wrappedDek)
        throwable?.let { throw it }
        return result
    }
}

class UnlockVaultFromStoredMetadataUseCaseTest {
    private val cryptoManager = FakeCryptoManagerPort()
    private val unlockVaultUseCase = FakeUnlockVaultUseCase(cryptoManager)
    private val vaultMetadataPort = FakeVaultMetadataPort()
    private val cloudSyncPort = FakeCloudSyncPort()

    private lateinit var useCase: UnlockVaultFromStoredMetadataUseCase

    @BeforeEach
    fun setUp() {
        useCase =
            UnlockVaultFromStoredMetadataUseCase(
                unlockVaultUseCase = unlockVaultUseCase,
                cryptoManager = cryptoManager,
                vaultMetadataPort = vaultMetadataPort,
                cloudSyncPort = cloudSyncPort,
            )
    }

    @Test
    fun `SC-ARCH-01-01 local metadata unlock delegates to UnlockVaultUseCase`() =
        runTest {
            val salt = ByteArray(16) { 0x11 }
            val wrapped = ByteArray(32) { 0x22 }
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"
            cryptoManager.decodeBase64Override = { encoded ->
                when (encoded) {
                    "salt-b64" -> salt
                    "wrapped-b64" -> wrapped
                    else -> error("Unexpected base64 input: $encoded")
                }
            }
            unlockVaultUseCase.result = Result.success(Unit)

            val result = useCase("pw")

            assertTrue(result.isSuccess)
            assertEquals(1, unlockVaultUseCase.calls.size)
            val call = unlockVaultUseCase.calls.single()
            assertEquals("pw", call.password)
            assertTrue(salt.contentEquals(call.salt))
            assertTrue(wrapped.contentEquals(call.wrappedDek))
            assertEquals(0, cloudSyncPort.count("fetchVaultMetadata"))
        }

    @Test
    fun `SC-ARCH-01-02 cloud metadata unlock fetches persists and unlocks`() =
        runTest {
            val salt = ByteArray(16) { 0x11 }
            val wrapped = ByteArray(32) { 0x22 }
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cloudSyncPort.fetchVaultMetadataResult =
                Result.success(
                    VaultMetadata(
                        // ENC-356 slice D: current-generation salt string, so no rewrap runs.
                        salt = "v2:600000:c2FsdA==",
                        verification = "verification-b64",
                        wrappedDek = "cloud-wrapped",
                    ),
                )
            cryptoManager.decodeBase64Override = { encoded ->
                when (encoded) {
                    "c2FsdA==" -> salt
                    "cloud-wrapped" -> wrapped
                    else -> error("Unexpected base64 input: $encoded")
                }
            }
            unlockVaultUseCase.result = Result.success(Unit)

            val result = useCase("pw")

            assertTrue(result.isSuccess)
            assertEquals(listOf("v2:600000:c2FsdA=="), vaultMetadataPort.savedSalts)
            assertEquals(listOf("cloud-wrapped"), vaultMetadataPort.savedWrappedDeks)
        }

    @Test
    fun `ENC-356 legacy local vault rewraps to current KDF parameters after unlock`() =
        runTest {
            val salt = ByteArray(16) { 0x11 }
            val wrapped = ByteArray(32) { 0x22 }
            vaultMetadataPort.salt = "bGVnYWN5LXNhbHQ="
            vaultMetadataPort.wrappedDek = "wrapped-b64"
            cryptoManager.decodeBase64Override = { encoded ->
                when (encoded) {
                    "bGVnYWN5LXNhbHQ=" -> salt
                    "wrapped-b64" -> wrapped
                    else -> error("Unexpected base64 input: $encoded")
                }
            }
            unlockVaultUseCase.result = Result.success(Unit)

            val result = useCase("pw")

            assertTrue(result.isSuccess)
            // Same salt bytes, now declaring the current iteration count.
            val expectedSalt =
                "v2:600000:" +
                    java.util.Base64
                        .getEncoder()
                        .encodeToString(salt)
            assertEquals(expectedSalt, vaultMetadataPort.salt)
            assertEquals(1, vaultMetadataPort.savedSalts.size)
            assertEquals(expectedSalt, vaultMetadataPort.savedSalts.last())
            assertEquals(
                java.util.Base64
                    .getEncoder()
                    .encodeToString(wrapped),
                vaultMetadataPort.wrappedDek,
            )
        }

    @Test
    fun `ENC-356 wrong password persists nothing and never rewraps`() =
        runTest {
            vaultMetadataPort.salt = "bGVnYWN5LXNhbHQ="
            vaultMetadataPort.wrappedDek = "wrapped-b64"
            cryptoManager.decodeBase64Override = { encoded ->
                when (encoded) {
                    "bGVnYWN5LXNhbHQ=" -> ByteArray(16) { 0x11 }
                    "wrapped-b64" -> ByteArray(32) { 0x22 }
                    else -> error("Unexpected base64 input: $encoded")
                }
            }
            unlockVaultUseCase.result = Result.failure(IllegalStateException("bad tag"))

            val result = useCase("wrong")

            assertTrue(result.isFailure)
            assertEquals("bGVnYWN5LXNhbHQ=", vaultMetadataPort.salt)
            assertEquals("wrapped-b64", vaultMetadataPort.wrappedDek)
            assertTrue(vaultMetadataPort.savedSalts.isEmpty())
            assertTrue(vaultMetadataPort.savedWrappedDeks.isEmpty())
        }

    @Test
    fun `SC-ARCH-01-03 cloud metadata missing returns failure`() =
        runTest {
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cloudSyncPort.fetchVaultMetadataResult = Result.success(null)

            val result = useCase("pw")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals("Cloud vault metadata missing", result.exceptionOrNull()?.message)
            assertTrue(unlockVaultUseCase.calls.isEmpty())
            assertTrue(vaultMetadataPort.savedSalts.isEmpty())
            assertTrue(vaultMetadataPort.savedWrappedDeks.isEmpty())
        }

    @Test
    fun `cloud vault blank salt returns typed failure and persists nothing`() =
        runTest {
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cloudSyncPort.fetchVaultMetadataResult =
                Result.success(
                    VaultMetadata(salt = "  ", verification = null, wrappedDek = "cloud-wrapped"),
                )

            val result = useCase("pw")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals("Cloud vault salt missing", result.exceptionOrNull()?.message)
            assertTrue(unlockVaultUseCase.calls.isEmpty())
            assertTrue(vaultMetadataPort.savedSalts.isEmpty())
            assertTrue(vaultMetadataPort.savedWrappedDeks.isEmpty())
        }

    @Test
    fun `cloud vault missing wrapped DEK returns typed failure and persists nothing`() =
        runTest {
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cloudSyncPort.fetchVaultMetadataResult =
                Result.success(
                    VaultMetadata(salt = "v2:600000:c2FsdA==", verification = null, wrappedDek = null),
                )

            val result = useCase("pw")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals("Cloud wrapped DEK missing", result.exceptionOrNull()?.message)
            assertTrue(unlockVaultUseCase.calls.isEmpty())
            assertTrue(vaultMetadataPort.savedSalts.isEmpty())
            assertTrue(vaultMetadataPort.savedWrappedDeks.isEmpty())
        }

    @Test
    fun `cloud vault blank wrapped DEK returns typed failure`() =
        runTest {
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cloudSyncPort.fetchVaultMetadataResult =
                Result.success(
                    VaultMetadata(salt = "v2:600000:c2FsdA==", verification = null, wrappedDek = "  "),
                )

            val result = useCase("pw")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals("Cloud wrapped DEK missing", result.exceptionOrNull()?.message)
            assertTrue(unlockVaultUseCase.calls.isEmpty())
            assertTrue(vaultMetadataPort.savedSalts.isEmpty())
            assertTrue(vaultMetadataPort.savedWrappedDeks.isEmpty())
        }

    @Test
    fun `cancellation from cloud fetch propagates unchanged`() =
        runTest {
            val cancellation = CancellationException("cancelled")
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cloudSyncPort.fetchVaultMetadataResult = Result.failure(cancellation)

            val error = assertFailsWith<CancellationException> { useCase("pw") }

            assertSame(cancellation, error)
        }

    @Test
    fun `cancellation from cloud unlock propagates unchanged and persists nothing`() =
        runTest {
            val cancellation = CancellationException("cancelled")
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cloudSyncPort.fetchVaultMetadataResult =
                Result.success(
                    VaultMetadata(
                        salt = "v2:600000:c2FsdA==",
                        verification = null,
                        wrappedDek = "cloud-wrapped",
                    ),
                )
            cryptoManager.decodeBase64Override = { encoded ->
                when (encoded) {
                    "c2FsdA==" -> ByteArray(16) { 0x11 }
                    "cloud-wrapped" -> ByteArray(32) { 0x22 }
                    else -> error("Unexpected base64 input: $encoded")
                }
            }
            unlockVaultUseCase.throwable = cancellation

            val error = assertFailsWith<CancellationException> { useCase("pw") }

            assertSame(cancellation, error)
            assertTrue(vaultMetadataPort.savedSalts.isEmpty())
            assertTrue(vaultMetadataPort.savedWrappedDeks.isEmpty())
        }
}
