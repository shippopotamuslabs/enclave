package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts a CAC session for a chat and binds it (ENC-384): delegates to the
 * lifecycle port, which owns daemon create plus the provisioning poll and
 * persists the binding before returning. Throws CacRemoteException
 * subtypes from the port for transport/configuration failures.
 */
@Singleton
class StartCacSessionUseCase
    @Inject
    constructor(
        private val lifecyclePort: CacSessionLifecyclePort,
    ) {
        suspend operator fun invoke(
            chatId: String,
            environment: String?,
            project: String?,
        ): CacChatBinding = lifecyclePort.createAndBind(chatId, environment, project)
    }
