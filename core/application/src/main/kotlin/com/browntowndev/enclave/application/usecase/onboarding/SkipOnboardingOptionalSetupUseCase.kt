package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import javax.inject.Inject

/**
 * Records the not-chosen state for every optional pack when the user skips
 * optional setup in onboarding (ENC-860).
 *
 * Skipping is not a decline and never queues a download: the pack keeps its
 * configure empty state in the feature, and the download screen still offers it
 * on an explicit Download tap. The catalog comes from the persisted cache filled
 * by startup initialization; when no cache exists the stored decisions stay
 * untouched because an absent entry already resolves to NOT_CHOSEN.
 * The canonical decision keys come from the domain catalog enumeration.
 */
class SkipOnboardingOptionalSetupUseCase
    @Inject
    constructor(
        private val modelConfigFetcher: ModelConfigFetcherPort,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
    ) {
        suspend operator fun invoke() {
            val catalog = modelConfigFetcher.getPersistedParsedCatalog().getOrNull() ?: return
            optionalPackDecisionPort.setDecisions(
                catalog.optionalPackDecisionIds().associateWith { OptionalPackDecision.NOT_CHOSEN },
            )
        }
    }
