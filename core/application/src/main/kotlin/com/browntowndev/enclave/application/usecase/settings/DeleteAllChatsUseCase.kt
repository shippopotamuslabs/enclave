package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ChatPort
import javax.inject.Inject

/** Deletes every chat tracked by [chatRepository]. */
open class DeleteAllChatsUseCase
    @Inject
    constructor(
        private val chatRepository: ChatPort,
    ) {
        open suspend operator fun invoke() {
            chatRepository.deleteAllChats()
        }
    }
