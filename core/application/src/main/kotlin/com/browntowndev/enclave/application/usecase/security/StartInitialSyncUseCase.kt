package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SyncOrchestrator
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import javax.inject.Inject

/**
 * Starts initial cloud sync through the durable WorkManager [SyncOrchestrator] so long-running
 * first sign-in sync survives backgrounding/sleep, and exposes explicit retry for sync + indexing.
 */
open class StartInitialSyncUseCase
    @Inject
    constructor(
        private val syncOrchestrator: SyncOrchestrator,
        private val entitlementPort: EntitlementPort,
        private val embeddingRegenerationEnqueuePort: EmbeddingRegenerationEnqueuePort,
    ) {
        open suspend operator fun invoke(uploadLocalFirst: Boolean = true): StartCloudSyncResult =
            when (entitlementPort.entitlementState.value) {
                is EntitlementState.NotEntitled -> StartCloudSyncResult.SubscriptionRequired
                is EntitlementState.Unknown ->
                    StartCloudSyncResult.Failed(IllegalStateException("Entitlement state unknown"))
                is EntitlementState.SignedOut ->
                    StartCloudSyncResult.Failed(IllegalStateException("Signed out"))
                is EntitlementState.Entitled -> {
                    val result = syncOrchestrator.startInitialSync(uploadLocalFirst)
                    if (result.isSuccess) {
                        StartCloudSyncResult.Started
                    } else {
                        StartCloudSyncResult.Failed(
                            result.exceptionOrNull() ?: IllegalStateException("Initial sync failed"),
                        )
                    }
                }
            }

        open suspend fun retrySyncAndIndexing() {
            val entitlement = entitlementPort.entitlementState.value
            if (entitlement !is EntitlementState.NotEntitled && entitlement !is EntitlementState.SignedOut) {
                syncOrchestrator.enqueueInitialSync(uploadLocalFirst = false)
            }
            embeddingRegenerationEnqueuePort.enqueueFullRegeneration()
        }
    }
