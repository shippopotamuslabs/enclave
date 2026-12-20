package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.domain.model.sync.CloudSyncEventReplayResult

@Suppress("TooManyFunctions")
interface CloudSyncPort {
    /**
     * Starts listening to cloud changes and synchronizing them to the local database.
     * This should typically be called when the user is signed in and the app is foregrounded.
     */
    fun startListening()

    /**
     * Stops listening to cloud changes.
     * This should be called when the user signs out or the app goes to the background.
     */
    fun stopListening()

    /**
     * Stops listening to cloud changes and suspends until any active listener is detached and
     * buffered live events are cleared.
     */
    suspend fun stopListeningAndAwait() {
        stopListening()
    }

    /**
     * Terminates the local Firestore client instance and clears its on-disk persistence cache.
     */
    suspend fun clearLocalPersistence(): Result<Unit> = Result.success(Unit)

    /**
     * Pushes all local unsynced data to the cloud.
     * This is useful during the initial sign-in process to merge anonymous data.
     */
    suspend fun syncAllLocalDataToCloud(): Result<Unit>

    /**
     * Surgically synchronizes specific chats and messages to the cloud.
     */
    suspend fun syncEntitiesToCloud(
        chats: List<Chat>,
        messages: List<Message>,
    ): Result<Unit>

    /**
     * Fetches all locally pending-sync entities and pushes them to the cloud.
     * Called by SyncWorker on every triggered sync. Handles vault-lock check internally.
     */
    suspend fun syncPendingChanges(): Result<Unit>

    /**
     * Replays server-sequenced remote sync events into the local source of truth.
     */
    suspend fun syncRemoteChangesFromCloud(): Result<CloudSyncEventReplayResult>

    /**
     * Updates the user's vault salt in the cloud.
     */
    suspend fun updateVaultSalt(salt: String): Result<Unit>

    /**
     * Retrieves the user's vault salt from the cloud.
     */
    suspend fun getVaultSalt(): Result<String?>

    /**
     * Updates the user's vault verification ciphertext in the cloud.
     */
    suspend fun updateVaultVerificationData(ciphertext: String): Result<Unit>

    /**
     * Retrieves the user's vault verification ciphertext from the cloud.
     */
    suspend fun getVaultVerificationData(): Result<String?>

    /**
     * Persists the wrapped Data Encryption Key (`Base64(iv || aesGcm(KEK, dek))`) on the cloud
     * user document. Pass `null` to clear the field.
     */
    suspend fun updateWrappedDek(wrappedDek: String?): Result<Unit>

    /**
     * Retrieves the wrapped Data Encryption Key from the cloud user document.
     */
    suspend fun getWrappedDek(): Result<String?>

    /**
     * Atomically writes [VaultMetadata.salt], [VaultMetadata.verification] and
     * [VaultMetadata.wrappedDek] on the cloud user document. Null verification/wrappedDek
     * fields are written as Firestore deletes.
     */
    suspend fun uploadVaultMetadata(metadata: VaultMetadata): Result<Unit>

    /**
     * Fetches the cloud-side vault material in a single read. Returns `Result.success(null)`
     * when the user document does not exist or has no `vaultSalt` field yet.
     */
    suspend fun fetchVaultMetadata(): Result<VaultMetadata?>

    /**
     * Enqueues a background task to regenerate all embeddings for the local corpus.
     * Typically called after a full cloud sync.
     */
    fun enqueueEmbeddingRegeneration()

    /**
     * Deletes this user's cloud-side data (Firestore user subtree). Does not sign the user out —
     * callers typically invoke [com.browntowndev.enclave.application.port.auth.AuthManagerPort.signOut] after success.
     */
    suspend fun deleteUserAccount(): Result<Unit>

    /**
     * Purges chat-related Firestore documents for the current user whose
     * updated_at is at or before [cutoffMillis] (ENC-632). The cutoff is the
     * user-confirmation instant captured before the local wipe; records
     * created or edited after it on any device must survive the purge.
     */
    suspend fun deleteAllChatsFromCloud(cutoffMillis: Long): Result<Unit>

    /**
     * Purges studio media/album Firestore documents at or before [cutoffMillis] (ENC-632).
     */
    suspend fun deleteAllMediaFromCloud(cutoffMillis: Long): Result<Unit>

    /**
     * Purges memories Firestore documents at or before [cutoffMillis] (ENC-632).
     */
    suspend fun deleteAllMemoriesFromCloud(cutoffMillis: Long): Result<Unit>

    /**
     * Purges artifact/document Firestore documents at or before [cutoffMillis] (ENC-632).
     */
    suspend fun deleteAllArtifactsFromCloud(cutoffMillis: Long): Result<Unit>

    /**
     * Retrieves the count of sync events that are remaining to be applied.
     */
    suspend fun getRemainingEventsCount(): Result<Long> = Result.success(0L)

    /**
     * Reads feature settings from the cloud and applies them locally.
     * Used after replay to restore configuration/toggles.
     */
    suspend fun bootstrapFeatureSettings(): Result<Unit>

    /**
     * Triggers background cloud sync.
     */
    fun triggerSync()
}
