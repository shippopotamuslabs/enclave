package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class EmbeddingRegenerationCoordinator(
    private val workManager: WorkManager,
    @ApplicationScope private val externalScope: CoroutineScope,
    private val dataStore: DataStore<Preferences>? = null,
) {
    private val pendingMessageIds = mutableSetOf<String>()
    private val pendingMemoryIds = mutableSetOf<String>()
    private val pendingDocumentIds = mutableSetOf<String>()
    private var fullScanPending = false
    private var workScheduled = false
    private var debounceJob: Job? = null
    private val mutex = Mutex()

    fun enqueueMessage(messageId: String) {
        externalScope.launch {
            mutex.withLock {
                pendingMessageIds.add(messageId)
                markPersistedPendingLocked()
                triggerWorker()
            }
        }
    }

    fun enqueueMemory(memoryId: String) {
        externalScope.launch {
            mutex.withLock {
                pendingMemoryIds.add(memoryId)
                markPersistedPendingLocked()
                triggerWorker()
            }
        }
    }

    fun enqueueDocument(documentId: String) {
        externalScope.launch {
            mutex.withLock {
                pendingDocumentIds.add(documentId)
                markPersistedPendingLocked()
                triggerWorker()
            }
        }
    }

    fun enqueueFullRegeneration() {
        externalScope.launch {
            mutex.withLock {
                fullScanPending = true
                markPersistedPendingLocked()
                triggerWorker()
            }
        }
    }

    private fun triggerWorker() {
        if (workScheduled) return
        debounceJob?.cancel()
        debounceJob =
            externalScope.launch {
                delay(DEBOUNCE_DELAY_MS)
                mutex.withLock {
                    if (workScheduled) return@withLock
                    workScheduled = true

                    val request =
                        OneTimeWorkRequestBuilder<EmbeddingRegenerationWorker>()
                            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                            .build()

                    // Unique work + in-memory gate: one WM request per burst of sync enqueues.
                    workManager.enqueueUniqueWork(
                        CloudSyncTrigger.WORK_EMBEDDING_REGEN,
                        ExistingWorkPolicy.KEEP,
                        request,
                    )
                }
            }
    }

    /** Called when [EmbeddingRegenerationWorker] finishes so a new burst can schedule again. */
    suspend fun onWorkerFinished() {
        mutex.withLock {
            workScheduled = false
            if (hasPendingLocked()) {
                triggerWorker()
            }
        }
    }

    suspend fun hasPendingWork(): Boolean = mutex.withLock { hasPendingLocked() }

    private fun hasPendingLocked(): Boolean =
        fullScanPending ||
            pendingMessageIds.isNotEmpty() ||
            pendingMemoryIds.isNotEmpty() ||
            pendingDocumentIds.isNotEmpty()

    suspend fun consumePending(includePersistedFallback: Boolean = true): PendingWork =
        mutex.withLock {
            val messages = pendingMessageIds.toList()
            val memories = pendingMemoryIds.toList()
            val documents = pendingDocumentIds.toList()
            val full = fullScanPending

            pendingMessageIds.clear()
            pendingMemoryIds.clear()
            pendingDocumentIds.clear()
            fullScanPending = false

            val batch = PendingWork(messages, memories, documents, full)
            if (includePersistedFallback && batch.isEmpty() && isPersistedPending()) {
                batch.copy(fullScanPending = true)
            } else {
                batch
            }
        }

    suspend fun markFailed(work: PendingWork) {
        mutex.withLock {
            pendingMessageIds.addAll(work.messageIds)
            pendingMemoryIds.addAll(work.memoryIds)
            pendingDocumentIds.addAll(work.documentIds)
            if (work.fullScanPending) fullScanPending = true
        }
    }

    suspend fun markCompletedIfIdle() {
        mutex.withLock {
            if (!hasPendingLocked()) {
                setPersistedPendingLocked(false)
            }
        }
    }

    suspend fun resumeIfPending() {
        mutex.withLock {
            val hasPending = hasPendingLocked() || isPersistedPending()
            if (!hasPending) return@withLock
            val existingInfos =
                workManager
                    .getWorkInfosForUniqueWorkFlow(CloudSyncTrigger.WORK_EMBEDDING_REGEN)
                    .first()
            val alreadyScheduled =
                existingInfos.any { info ->
                    info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED
                }
            if (alreadyScheduled) return@withLock
            fullScanPending = true
            workScheduled = false
            triggerWorker()
        }
    }

    suspend fun clearPending() {
        debounceJob?.cancel()
        debounceJob = null
        mutex.withLock {
            pendingMessageIds.clear()
            pendingMemoryIds.clear()
            pendingDocumentIds.clear()
            fullScanPending = false
            workScheduled = false
            setPersistedPendingLocked(false)
        }
    }

    private suspend fun markPersistedPendingLocked() {
        setPersistedPendingLocked(true)
    }

    private suspend fun setPersistedPendingLocked(pending: Boolean) {
        val store = dataStore ?: return
        store.edit { prefs ->
            if (pending) {
                prefs[KEY_PENDING_FULL_RESCAN] = true
            } else {
                prefs.remove(KEY_PENDING_FULL_RESCAN)
            }
        }
    }

    private suspend fun isPersistedPending(): Boolean {
        val store = dataStore ?: return false
        return store.data.first()[KEY_PENDING_FULL_RESCAN] == true
    }

    private companion object {
        const val DEBOUNCE_DELAY_MS = 500L
        val KEY_PENDING_FULL_RESCAN = booleanPreferencesKey("embedding_regen_pending")
    }
}

data class PendingWork(
    val messageIds: List<String>,
    val memoryIds: List<String>,
    val documentIds: List<String>,
    val fullScanPending: Boolean = false,
) {
    fun isEmpty() = messageIds.isEmpty() && memoryIds.isEmpty() && documentIds.isEmpty() && !fullScanPending
}
