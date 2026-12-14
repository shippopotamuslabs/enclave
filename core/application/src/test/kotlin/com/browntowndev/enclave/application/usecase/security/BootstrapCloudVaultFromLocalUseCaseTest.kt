package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class BootstrapCloudVaultFromLocalUseCaseTest {
    private lateinit var metadata: FakeMetadata
    private lateinit var cloud: FakeCloud
    private lateinit var useCase: BootstrapCloudVaultFromLocalUseCase

    @BeforeEach
    fun setUp() {
        metadata = FakeMetadata()
        cloud = FakeCloud()
        useCase = BootstrapCloudVaultFromLocalUseCase(metadata, cloud)
    }

    @Test
    fun `bootstrap uploads local salt wrappedDek and verification`() =
        runTest {
            metadata.salt = "local-salt"
            metadata.wrapped = "local-wrapped"
            metadata.verification = "local-verification"

            useCase().getOrThrow()

            assertEquals(
                VaultMetadata(
                    salt = "local-salt",
                    verification = "local-verification",
                    wrappedDek = "local-wrapped",
                ),
                cloud.lastUploadedMetadata,
            )
        }

    @Test
    fun `bootstrap fails when local salt missing`() =
        runTest {
            metadata.salt = null
            metadata.wrapped = "local-wrapped"

            val result = useCase()

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals(
                "Cannot bootstrap cloud vault: local salt is missing",
                result.exceptionOrNull()?.message,
            )
            assertNull(cloud.lastUploadedMetadata)
        }

    @Test
    fun `bootstrap fails when local salt blank`() =
        runTest {
            metadata.salt = "  "
            metadata.wrapped = "local-wrapped"

            val result = useCase()

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals(
                "Cannot bootstrap cloud vault: local salt is missing",
                result.exceptionOrNull()?.message,
            )
            assertNull(cloud.lastUploadedMetadata)
        }

    @Test
    fun `bootstrap fails when local wrappedDek missing`() =
        runTest {
            metadata.salt = "local-salt"
            metadata.wrapped = null

            val result = useCase()

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals(
                "Cannot bootstrap cloud vault: local wrappedDek is missing",
                result.exceptionOrNull()?.message,
            )
            assertNull(cloud.lastUploadedMetadata)
        }

    @Test
    fun `bootstrap fails when local wrappedDek blank`() =
        runTest {
            metadata.salt = "local-salt"
            metadata.wrapped = "  "

            val result = useCase()

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals(
                "Cannot bootstrap cloud vault: local wrappedDek is missing",
                result.exceptionOrNull()?.message,
            )
            assertNull(cloud.lastUploadedMetadata)
        }

    @Test
    fun `bootstrap propagates CancellationException from local read`() =
        runTest {
            val cancellation = CancellationException("cancelled")
            metadata.getSaltThrowable = cancellation

            val error = assertFailsWith<CancellationException> { useCase() }

            assertSame(cancellation, error)
        }

    @Test
    fun `bootstrap propagates CancellationException from upload`() =
        runTest {
            val cancellation = CancellationException("cancelled")
            metadata.salt = "local-salt"
            metadata.wrapped = "local-wrapped"
            cloud.uploadThrowable = cancellation

            val error = assertFailsWith<CancellationException> { useCase() }

            assertSame(cancellation, error)
        }

    private class FakeMetadata : VaultMetadataPort {
        var salt: String? = null
        var verification: String? = null
        var wrapped: String? = null
        var getSaltThrowable: Throwable? = null

        override suspend fun getVaultSalt(): String? {
            getSaltThrowable?.let { throw it }
            return salt
        }

        override suspend fun saveVaultSalt(salt: String) {
            this.salt = salt
        }

        override suspend fun getVaultVerificationData(): String? = verification

        override suspend fun saveVaultVerificationData(ciphertext: String?) {
            verification = ciphertext
        }

        override suspend fun getWrappedDek(): String? = wrapped

        override suspend fun saveWrappedDek(wrappedDek: String?) {
            wrapped = wrappedDek
        }
    }

    private class FakeCloud : CloudSyncPort {
        var lastUploadedMetadata: VaultMetadata? = null
        var uploadThrowable: Throwable? = null

        override fun startListening() = Unit

        override fun stopListening() = Unit

        override suspend fun syncAllLocalDataToCloud(): Result<Unit> = Result.success(Unit)

        override suspend fun syncEntitiesToCloud(
            chats: List<Chat>,
            messages: List<Message>,
        ): Result<Unit> = Result.success(Unit)

        override suspend fun syncPendingChanges(): Result<Unit> = Result.success(Unit)

        override suspend fun syncRemoteChangesFromCloud(): Result<com.browntowndev.enclave.domain.model.sync.CloudSyncEventReplayResult> =
            Result.success(
                com.browntowndev.enclave.domain.model.sync.CloudSyncEventReplayResult(
                    eventsApplied = 0,
                    lastAppliedSequence = 0,
                    hasMore = false,
                ),
            )

        override suspend fun updateVaultSalt(salt: String): Result<Unit> = Result.success(Unit)

        override suspend fun getVaultSalt(): Result<String?> = Result.success(null)

        override suspend fun updateVaultVerificationData(ciphertext: String): Result<Unit> = Result.success(Unit)

        override suspend fun getVaultVerificationData(): Result<String?> = Result.success(null)

        override suspend fun updateWrappedDek(wrappedDek: String?): Result<Unit> = Result.success(Unit)

        override suspend fun getWrappedDek(): Result<String?> = Result.success(null)

        override suspend fun uploadVaultMetadata(metadata: VaultMetadata): Result<Unit> {
            uploadThrowable?.let { throw it }
            lastUploadedMetadata = metadata
            return Result.success(Unit)
        }

        override suspend fun fetchVaultMetadata(): Result<VaultMetadata?> = Result.success(null)

        override suspend fun deleteUserAccount(): Result<Unit> = Result.success(Unit)

        override suspend fun deleteAllChatsFromCloud(cutoffMillis: Long): Result<Unit> = Result.success(Unit)

        override suspend fun deleteAllMediaFromCloud(cutoffMillis: Long): Result<Unit> = Result.success(Unit)

        override suspend fun deleteAllMemoriesFromCloud(cutoffMillis: Long): Result<Unit> = Result.success(Unit)

        override suspend fun deleteAllArtifactsFromCloud(cutoffMillis: Long): Result<Unit> = Result.success(Unit)

        override fun enqueueEmbeddingRegeneration() = Unit

        override suspend fun bootstrapFeatureSettings(): Result<Unit> = Result.success(Unit)

        override fun triggerSync() = Unit
    }
}
