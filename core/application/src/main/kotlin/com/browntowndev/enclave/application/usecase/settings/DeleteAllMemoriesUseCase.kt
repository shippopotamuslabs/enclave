package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.MemoriesPort
import javax.inject.Inject

/** Deletes every memory row tracked by [memoriesRepository]. */
open class DeleteAllMemoriesUseCase
    @Inject
    constructor(
        private val memoriesRepository: MemoriesPort,
    ) {
        open suspend operator fun invoke() {
            memoriesRepository.deleteAllMemories()
        }
    }
