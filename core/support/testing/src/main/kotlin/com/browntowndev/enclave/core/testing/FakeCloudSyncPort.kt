package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.sync.CloudSyncEventReplayResult
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import kotlinx.coroutines.delay

/**
 * In-memory [CloudSyncPort] fake (ENC-28). Records every call in order in [calls];
 * results are test-controlled vars. Mirrors the defaults the MockK relaxed mocks
 * provided (successful no-ops).
 */
// ENC-943 (TooManyFunctions, 27 functions): Test fake mirrors the port contract it substitutes.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class FakeCloudSyncPort : CloudSyncPort {
    val calls = mutableListOf<String>()

    var syncAllResult: Result<Unit> = Result.success(Unit)
    var syncRemoteResult: Result<CloudSyncEventReplayResult> =
        Result.success(CloudSyncEventReplayResult(eventsApplied = 0, lastAppliedSequence = 0, hasMore = false))

    /** Queued [syncRemoteChangesFromCloud] results (returnsMany-style); drained before [syncRemoteResult]. */
    val syncRemoteResults = ArrayDeque<Result<CloudSyncEventReplayResult>>()

    /** Result returned by [bootstrapFeatureSettings]. */
    var bootstrapResult: Result<Unit> = Result.success(Unit)

    /** Result returned by [fetchVaultMetadata]. */
    var fetchVaultMetadataResult: Result<VaultMetadata?> = Result.success(null)
    var vaultSaltResult: Result<String?> = Result.success(null)
    var wrappedDekResult: Result<String?> = Result.success(null)
    var verificationResult: Result<String?> = Result.success(null)

    /** Artificial latency for getVaultSalt (virtual-time friendly). */
    var vaultSaltDelayMs: Long = 0

    var getVerificationDataCallCount = 0

    val uploadedVaultMetadata = mutableListOf<VaultMetadata>()

    /** Optional shared event log for cross-collaborator ordering assertions. */
    var events: MutableList<String>? = null

    private fun record(name: String) {
        calls += name
        events?.add(name)
    }

    fun count(name: String): Int = calls.count { it == name }

    var remainingEventsResult: Result<Long> = Result.success(0L)

    override suspend fun getRemainingEventsCount(): Result<Long> {
        record("getRemainingEventsCount")
        return remainingEventsResult
    }

    override fun startListening() {
        record("startListening")
    }

    override fun stopListening() {
        record("stopListening")
    }

    var stopListeningAndAwaitFailure: Throwable? = null

    override suspend fun stopListeningAndAwait() {
        record("stopListeningAndAwait")
        stopListeningAndAwaitFailure?.let { throw it }
    }

    var clearLocalPersistenceResult: Result<Unit> = Result.success(Unit)

    override suspend fun clearLocalPersistence(): Result<Unit> {
        record("clearLocalPersistence")
        return clearLocalPersistenceResult
    }

    override suspend fun syncAllLocalDataToCloud(): Result<Unit> {
        record("syncAll")
        return syncAllResult
    }

    override suspend fun syncEntitiesToCloud(chats: List<Chat>, messages: List<Message>): Result<Unit> {
        record("syncEntities")
        return Result.success(Unit)
    }

    /** Result returned by [syncPendingChanges] (ENC-28); defaults to the historical success. */
    var syncPendingResult: Result<Unit> = Result.success(Unit)

    /** When set, [syncPendingChanges] throws it instead of returning (ENC-28). */
    var syncPendingThrowable: Throwable? = null

    override suspend fun syncPendingChanges(): Result<Unit> {
        record("syncPending")
        syncPendingThrowable?.let { throw it }
        return syncPendingResult
    }

    override suspend fun syncRemoteChangesFromCloud(): Result<CloudSyncEventReplayResult> {
        record("syncRemote")
        return if (syncRemoteResults.isNotEmpty()) syncRemoteResults.removeFirst() else syncRemoteResult
    }

    override suspend fun updateVaultSalt(salt: String): Result<Unit> {
        record("updateVaultSalt")
        return Result.success(Unit)
    }

    override suspend fun getVaultSalt(): Result<String?> {
        record("getVaultSalt")
        if (vaultSaltDelayMs > 0) delay(vaultSaltDelayMs)
        return vaultSaltResult
    }

    override suspend fun updateVaultVerificationData(ciphertext: String): Result<Unit> {
        record("updateVaultVerificationData")
        return Result.success(Unit)
    }

    override suspend fun getVaultVerificationData(): Result<String?> {
        getVerificationDataCallCount++
        record("getVaultVerificationData")
        return verificationResult
    }

    override suspend fun updateWrappedDek(wrappedDek: String?): Result<Unit> {
        record("updateWrappedDek")
        return Result.success(Unit)
    }

    override suspend fun getWrappedDek(): Result<String?> {
        record("getWrappedDek")
        return wrappedDekResult
    }

    override suspend fun uploadVaultMetadata(metadata: VaultMetadata): Result<Unit> {
        record("uploadVaultMetadata")
        uploadedVaultMetadata += metadata
        return Result.success(Unit)
    }

    override suspend fun fetchVaultMetadata(): Result<VaultMetadata?> {
        record("fetchVaultMetadata")
        return fetchVaultMetadataResult
    }

    override fun enqueueEmbeddingRegeneration() {
        record("enqueueEmbeddingRegeneration")
    }

    /** Result returned by [deleteUserAccount] (ENC-28). */
    var deleteUserAccountResult: Result<Unit> = Result.success(Unit)

    override suspend fun deleteUserAccount(): Result<Unit> {
        record("deleteUserAccount")
        return deleteUserAccountResult
    }

    /** Results returned by the cloud-purge deletes (ENC-842); default success. */
    var deleteAllChatsResult: Result<Unit> = Result.success(Unit)
    var deleteAllMediaResult: Result<Unit> = Result.success(Unit)
    var deleteAllMemoriesResult: Result<Unit> = Result.success(Unit)
    var deleteAllArtifactsResult: Result<Unit> = Result.success(Unit)

    override suspend fun deleteAllChatsFromCloud(cutoffMillis: Long): Result<Unit> {
        record("deleteAllChats")
        return deleteAllChatsResult
    }

    override suspend fun deleteAllMediaFromCloud(cutoffMillis: Long): Result<Unit> {
        record("deleteAllMedia")
        return deleteAllMediaResult
    }

    override suspend fun deleteAllMemoriesFromCloud(cutoffMillis: Long): Result<Unit> {
        record("deleteAllMemories")
        return deleteAllMemoriesResult
    }

    override suspend fun deleteAllArtifactsFromCloud(cutoffMillis: Long): Result<Unit> {
        record("deleteAllArtifacts")
        return deleteAllArtifactsResult
    }

    override suspend fun bootstrapFeatureSettings(): Result<Unit> {
        record("bootstrapFeatureSettings")
        return bootstrapResult
    }

    override fun triggerSync() {
        record("triggerSync")
    }
}
