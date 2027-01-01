package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Observes the CAC environment name bound to a chat (ENC-1427): the
 * working-diff header names the environment the tree belongs to. Emits
 * null while no binding exists for the chat.
 */
@Singleton
class GetChatCacEnvironmentUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
    ) {
        operator fun invoke(chatId: String): Flow<String?> =
            bindingStore.observe(chatId).map { binding -> binding?.environment }
    }
