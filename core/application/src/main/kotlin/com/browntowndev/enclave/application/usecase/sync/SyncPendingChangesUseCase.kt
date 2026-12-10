package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Application entry point for a pending-changes sync run (ENC-262).
 * Driving workers call only this use case; the cloud sync port stays
 * behind the application boundary.
 */
class SyncPendingChangesUseCase
    @Inject
    constructor(
        private val cloudSyncPort: CloudSyncPort,
    ) {
        sealed interface Outcome {
            data object Success : Outcome

            data class Failed(
                val cause: Throwable?,
            ) : Outcome
        }

        suspend operator fun invoke(): Outcome =
            try {
                val result = cloudSyncPort.syncPendingChanges()
                if (result.isSuccess) Outcome.Success else Outcome.Failed(result.exceptionOrNull())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Outcome.Failed(e)
            }
    }
