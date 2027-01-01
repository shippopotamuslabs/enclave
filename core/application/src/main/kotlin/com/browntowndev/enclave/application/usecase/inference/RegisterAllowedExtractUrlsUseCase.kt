package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import javax.inject.Inject

class RegisterAllowedExtractUrlsUseCase
    @Inject
    constructor(
        private val store: AllowedExtractUrlStorePort,
    ) {
        operator fun invoke(
            chatId: ChatId?,
            text: String,
        ) = store.registerUrlsFromText(chatId, text)
    }
