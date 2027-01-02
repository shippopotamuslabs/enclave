package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stops the CAC session bound to a chat via daemon `checkpointStopSession`
 * (CAC-117 / ENC-1492): delegates to the lifecycle port and returns the
 * captured checkpoint reference. Failures propagate without marking the
 * session stopped so the dock can keep it running and offer retry.
 */
@Singleton
class StopCacSessionUseCase
    @Inject
    constructor(
        private val lifecyclePort: CacSessionLifecyclePort,
    ) {
        suspend operator fun invoke(chatId: String): CacCheckpointStopResult = lifecyclePort.stop(chatId)
    }
