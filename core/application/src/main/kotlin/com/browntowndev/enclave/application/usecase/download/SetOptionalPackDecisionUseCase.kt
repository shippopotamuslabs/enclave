package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import javax.inject.Inject

/**
 * Persists user decisions (opt-in or decline) for optional model packs/assets.
 */
open class SetOptionalPackDecisionUseCase
    @Inject
    constructor(
        private val decisionPort: OptionalPackDecisionPort,
    ) {
        open suspend operator fun invoke(
            packId: String,
            decision: OptionalPackDecision,
        ) {
            decisionPort.setDecision(packId, decision)
        }
    }
