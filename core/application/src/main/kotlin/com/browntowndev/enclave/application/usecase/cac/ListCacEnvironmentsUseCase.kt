package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lists CAC environments for the chat session chooser (ENC-384/ENC-1032).
 * Uses [CacSessionPort] so the gateway path works with no daemon URL or
 * MCP password. Failures return as [Result] so callers fold over the list
 * without treating the call as a connection test.
 */
@Singleton
class ListCacEnvironmentsUseCase
    @Inject
    constructor(
        private val sessionPort: CacSessionPort,
    ) {
        suspend operator fun invoke(): Result<List<CacEnvironmentInfo>> =
            try {
                Result.success(sessionPort.listEnvironments())
            } catch (error: CancellationException) {
                throw error
            } catch (error: CacRemoteException) {
                Result.failure(error)
            }
    }
