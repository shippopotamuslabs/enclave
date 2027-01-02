package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lists session checkpoints from the daemon via `checkpoint.list` (CAC-120 / ENC-1494).
 */
@Singleton
class ListCacSessionCheckpointsUseCase
    @Inject
    constructor(
        private val sessionPort: CacSessionPort,
    ) {
        suspend operator fun invoke(
            environment: String? = null,
            branch: String? = null,
        ): Result<List<CacSessionCheckpoint>> =
            try {
                Result.success(
                    sessionPort.listSessionCheckpoints(
                        environment = environment?.trim()?.takeIf { it.isNotEmpty() },
                        branch = branch?.trim()?.takeIf { it.isNotEmpty() },
                    ),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: CacRemoteException) {
                Result.failure(error)
            }
    }
