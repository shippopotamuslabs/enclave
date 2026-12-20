package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lists CAC environments for the chat session chooser (ENC-384/ENC-1032).
 * Uses [CacSessionPort] so the gateway path works with no daemon URL or
 * MCP password. Failures map onto [CacConnectionTestResult] so callers
 * only ever see that typed result.
 */
@Singleton
class ListCacEnvironmentsUseCase
    @Inject
    constructor(
        private val sessionPort: CacSessionPort,
    ) {
        suspend operator fun invoke(): CacConnectionTestResult =
            try {
                CacConnectionTestResult.Success(environments = sessionPort.listEnvironments())
            } catch (error: CancellationException) {
                throw error
            } catch (error: CacRemoteException) {
                CacConnectionTestResult.Failure(error.toConnectionDiagnostic())
            }
    }
