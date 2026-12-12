package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.NoopCacSessionLifecyclePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import javax.inject.Inject

/** Deletes every chat tracked by [chatRepository]. */
open class DeleteAllChatsUseCase
    @Inject
    constructor(
        private val chatRepository: ChatPort,
        private val cacLifecycle: CacSessionLifecyclePort = NoopCacSessionLifecyclePort,
    ) {
        open suspend operator fun invoke() {
            chatRepository.deleteAllChats()
            // Tombstone every bound session for deferred stop (ENC-388); the
            // chats are gone, so only daemon cleanup remains.
            cacLifecycle.stopAllBoundSessions()
        }
    }
