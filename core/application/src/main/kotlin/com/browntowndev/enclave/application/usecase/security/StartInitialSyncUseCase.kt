package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SyncOrchestratorPort
import javax.inject.Inject

/**
 * Starts initial cloud sync through the durable WorkManager [SyncOrchestratorPort] so long-running
 * first sign-in sync survives backgrounding/sleep, and exposes explicit retry for sync + indexing.
 */
open class StartInitialSyncUseCase
    @Inject
    constructor(
        private val syncOrchestrator: SyncOrchestratorPort,
        private val entitlementPort: EntitlementPort,
        private val embeddingRegenerationEnqueuePort: EmbeddingRegenerationEnqueuePort,
    ) {
        open suspend operator fun invoke(uploadLocalFirst: Boolean = true): StartCloudSyncResult =
            awaitInitialSync(uploadLocalFirst)

        /** Enqueues initial sync without awaiting completion, after the entitlement gate. */
        open suspend fun enqueue(uploadLocalFirst: Boolean = true): StartCloudSyncResult {
            entitlementPort.entitlementState.value.cloudSyncGateFailureOrNull()?.let { return it }
            syncOrchestrator.enqueueInitialSync(uploadLocalFirst)
            return StartCloudSyncResult.Started
        }

        /** Finds or enqueues initial sync and suspends until that work finishes, after the gate. */
        open suspend fun awaitInitialSync(uploadLocalFirst: Boolean = true): StartCloudSyncResult {
            entitlementPort.entitlementState.value.cloudSyncGateFailureOrNull()?.let { return it }
            val result = syncOrchestrator.awaitInitialSync(uploadLocalFirst)
            return if (result.isSuccess) {
                StartCloudSyncResult.Started
            } else {
                StartCloudSyncResult.Failed(
                    result.exceptionOrNull() ?: IllegalStateException("Initial sync failed"),
                )
            }
        }

        /** Cancels enqueued and running sync work through the orchestrator (ENC-1372). */
        open fun cancelSyncWork() = syncOrchestrator.cancelSyncWork()

        open suspend fun retrySyncAndIndexing() {
            if (entitlementPort.entitlementState.value.cloudSyncGateFailureOrNull() == null) {
                syncOrchestrator.enqueueInitialSync(uploadLocalFirst = false)
            }
            embeddingRegenerationEnqueuePort.enqueueFullRegeneration()
        }
    }
