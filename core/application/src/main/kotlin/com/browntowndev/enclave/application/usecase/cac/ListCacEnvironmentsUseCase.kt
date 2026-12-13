package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.cac.CacConnectionTesterPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lists CAC daemon environments for the chat session chooser (ENC-384
 * review): dedicated env-listing over the tester port, separate from
 * TestCacConnectionUseCase whose configure-check + single-attempt
 * handshake semantics belong to the settings test flow. The port returns
 * typed failures; an escaping CacRemoteException maps onto its diagnostic
 * here so callers only ever see CacConnectionTestResult.
 */
@Singleton
class ListCacEnvironmentsUseCase
    @Inject
    constructor(
        private val testerPort: CacConnectionTesterPort,
    ) {
        suspend operator fun invoke(): CacConnectionTestResult =
            try {
                testerPort.testConnection(CacConnectionTestRequest())
            } catch (error: CancellationException) {
                throw error
            } catch (error: CacRemoteException) {
                CacConnectionTestResult.Failure(error.toConnectionDiagnostic())
            }
    }
