package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import javax.inject.Inject

/** Reads the persisted interactive state for one living document (ENC-1088). */
class GetLibraryItemInteractiveStateUseCase
    @Inject
    constructor(
        private val statePort: LibraryItemStatePort,
    ) {
        suspend operator fun invoke(itemId: String): LibraryItemState? = statePort.getState(itemId)
    }

/**
 * Persists interactive state written through the viewer bridge (ENC-1088).
 * Returns false only when a strictly newer record already won (last-write-wins).
 */
class SaveLibraryItemInteractiveStateUseCase
    @Inject
    constructor(
        private val statePort: LibraryItemStatePort,
    ) {
        suspend operator fun invoke(state: LibraryItemState): Boolean = statePort.saveState(state)
    }
