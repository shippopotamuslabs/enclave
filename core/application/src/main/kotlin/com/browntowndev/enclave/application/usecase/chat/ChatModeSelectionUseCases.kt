package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.application.port.repository.UiSelectionPort
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class GetSelectedChatModeUseCase
    @Inject
    constructor(
        private val repository: UiSelectionPort,
    ) {
        operator fun invoke(): Flow<Mode> = repository.selectedChatMode
    }

class SetSelectedChatModeUseCase
    @Inject
    constructor(
        private val repository: UiSelectionPort,
    ) {
        suspend operator fun invoke(mode: Mode) = repository.setChatMode(mode)
    }
