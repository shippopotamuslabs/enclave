package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toCacAccess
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
        private val entitlementPort: EntitlementPort,
    ) {
        suspend operator fun invoke(
            chatId: String,
            environment: String?,
            project: String?,
            livingDocumentContext: LivingDocumentEditContext? = null,
        ): CacChatBinding {
            if (entitlementPort.entitlementState.value.toCacAccess() != CacAccess.Live) {
                throw CacRemoteException.NotConfigured
            }
            return lifecyclePort.createAndBind(chatId, environment, project, livingDocumentContext)
        }
    }
