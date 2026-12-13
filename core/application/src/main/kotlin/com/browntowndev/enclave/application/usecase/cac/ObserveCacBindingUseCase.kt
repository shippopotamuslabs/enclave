package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Observes the CAC session binding for a chat (ENC-384): the chat UI's
 * session banner is driven by this host-side record, never by daemon
 * polling from the UI layer.
 */
@Singleton
class ObserveCacBindingUseCase
    @Inject
    constructor(
        private val lifecyclePort: CacSessionLifecyclePort,
    ) {
        operator fun invoke(chatId: String): Flow<CacChatBinding?> = lifecyclePort.observeBinding(chatId)
    }
