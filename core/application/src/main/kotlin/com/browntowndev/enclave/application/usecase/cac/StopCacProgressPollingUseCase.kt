package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionProgressStarterPort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stops background progress polling for a chat's bound CAC session
 * (ENC-390); delegates to the foreground-service starter port.
 */
@Singleton
class StopCacProgressPollingUseCase
    @Inject
    constructor(
        private val starterPort: CacSessionProgressStarterPort,
    ) {
        operator fun invoke(chatId: String) = starterPort.stop(chatId)
    }
