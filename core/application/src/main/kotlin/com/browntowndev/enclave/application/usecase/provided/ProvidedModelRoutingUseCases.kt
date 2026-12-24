package com.browntowndev.enclave.application.usecase.provided

import com.browntowndev.enclave.application.port.repository.ProvidedModelRoutingPort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.enforcePinningInvariant
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Observes the per-model Provided routing configurations (ENC-1077). */
class ObserveProvidedModelRoutingUseCase
    @Inject
    constructor(
        private val providedModelRoutingPort: ProvidedModelRoutingPort,
    ) {
        operator fun invoke(): StateFlow<Map<String, OpenRouterRoutingConfiguration>> =
            providedModelRoutingPort.snapshot

        /** The current configurations without collecting the flow. */
        fun current(): Map<String, OpenRouterRoutingConfiguration> = providedModelRoutingPort.snapshot.value
    }

/** Stores the routing configuration for one Provided model (ENC-1077). */
class SaveProvidedModelRoutingUseCase
    @Inject
    constructor(
        private val providedModelRoutingPort: ProvidedModelRoutingPort,
    ) {
        suspend operator fun invoke(
            modelId: String,
            configuration: OpenRouterRoutingConfiguration,
        ) {
            // Model-id normalization (trim, blank guard) is owned by the
            // port implementation; see ProvidedModelRoutingPort KDoc.
            providedModelRoutingPort.setForModel(
                modelId = modelId,
                configuration = configuration.enforcePinningInvariant(),
            )
        }
    }
