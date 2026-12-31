package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.Message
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
     * Called by SyncWorker on every triggered sync.
     */
    suspend fun syncPendingChanges(): Result<Unit>

    /**
     * Replays server-sequenced remote sync events into the local source of truth.
     */
    suspend fun syncRemoteChangesFromCloud(): Result<CloudSyncEventReplayResult>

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
