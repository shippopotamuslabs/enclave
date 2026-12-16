package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import javax.inject.Inject

/** Settings-row presence for one standalone local model, dual-checked against disk (ENC-911). */
data class LocalModelPresenceRow(
    val assetId: LocalModelId,
    val presence: PackPresenceState,
    val hasFailedDownload: Boolean,
)

/**
 * Computes on-disk presence for every registered local model so the Local Models
 * sheet never presents catalog/registry state as installed. Mirrors the pack
 * settings flow: one-shot snapshot, retriggered by the caller when assets or
 * download state change.
 */
open class GetLocalModelPresenceForSettingsUseCase
    @Inject
    constructor(
        private val modelPackVerifier: ModelPackVerifierPort,
        private val localModelRepository: LocalModelPort,
    ) {
        open suspend operator fun invoke(failedDownloadShas: Set<String> = emptySet()): Map<LocalModelId, LocalModelPresenceRow> {
            val failedShas = failedDownloadShas.mapTo(mutableSetOf()) { it.lowercase() }
            return localModelRepository
                .getAllLocalAssets()
                .associateBy({ it.metadata.id }) { asset ->
                    LocalModelPresenceRow(
                        assetId = asset.metadata.id,
                        presence = modelPackVerifier.verifyStandalonePresence(asset),
                        hasFailedDownload = asset.metadata.sha256.lowercase() in failedShas,
                    )
                }
        }
    }
