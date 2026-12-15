package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

open class ObserveOptionalPackDecisionsUseCase
    @Inject
    constructor(
        private val decisionPort: OptionalPackDecisionPort,
    ) {
        open operator fun invoke(): Flow<Map<String, OptionalPackDecision>> = decisionPort.observeDecisions()
    }
