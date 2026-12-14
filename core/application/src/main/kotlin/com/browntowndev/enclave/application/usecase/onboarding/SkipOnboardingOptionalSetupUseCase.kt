package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.resolveOptionalPackId
import javax.inject.Inject

/**
 * Records the not-chosen state for every optional pack when the user skips
 * optional setup in onboarding (ENC-860).
 *
 * Skipping is not a decline and never queues a download: the pack keeps its
 * configure empty state in the feature, and the download screen still offers it
 * on an explicit Download tap. The catalog comes from the persisted cache filled
 * by startup initialization; when no cache exists the stored decisions stay
 * untouched because an absent entry already resolves to [OptionalPackDecision.NOT_CHOSEN].
 */
class SkipOnboardingOptionalSetupUseCase
    @Inject
    constructor(
        private val modelConfigFetcher: ModelConfigFetcherPort,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
    ) {
        suspend operator fun invoke() {
            val catalog = modelConfigFetcher.getPersistedParsedCatalog().getOrNull() ?: return
            for (packId in catalog.optionalPackIds()) {
                optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.NOT_CHOSEN)
            }
        }
    }

/**
 * Canonical decision keys for every optional catalog pack and standalone optional asset.
 * Pack members are keyed by their pack, matching the download screen grouping.
 */
internal fun ParsedModelCatalog.optionalPackIds(): Set<String> {
    val packMemberShas =
        packs
            .flatMap { pack -> pack.members.map { it.asset.metadata.sha256.lowercase() } }
            .toSet()
    return buildSet {
        for (pack in packs) {
            if (!pack.isEssential) {
                add(pack.packId)
            }
        }
        for (asset in assets) {
            if (asset.metadata.sha256.lowercase() in packMemberShas) continue
            resolveOptionalPackId(asset, this@optionalPackIds)?.let(::add)
        }
    }
}
