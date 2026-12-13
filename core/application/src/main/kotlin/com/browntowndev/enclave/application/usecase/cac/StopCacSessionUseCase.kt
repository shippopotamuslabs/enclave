package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stops the CAC session bound to a chat (ENC-384): delegates to the
 * lifecycle port, which stops the daemon session and records the terminal
 * binding (tombstoning for deferred retry when the daemon is unreachable).
 */
@Singleton
class StopCacSessionUseCase
    @Inject
    constructor(
        private val lifecyclePort: CacSessionLifecyclePort,
    ) {
        suspend operator fun invoke(chatId: String) = lifecyclePort.stop(chatId)
    }
