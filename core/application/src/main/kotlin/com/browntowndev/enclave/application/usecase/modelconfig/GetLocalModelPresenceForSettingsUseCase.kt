package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

/** Settings-row presence for one standalone local model, dual-checked against disk (ENC-911). */
data class LocalModelPresenceRow(
    val assetId: LocalModelId,
    val presence: PackPresenceState,
    val hasFailedDownload: Boolean,
)

/**
 * Computes on-disk presence for every registered local model so the Local Models
 * sheet never presents catalog/registry state as installed. The caller passes
 * the asset snapshot that triggered the computation (ENC-911); each asset is
 * verified in isolation so one corrupt row degrades to NEEDS_DOWNLOAD for that
 * row only instead of failing the whole map.
 */
open class GetLocalModelPresenceForSettingsUseCase
    @Inject
    constructor(
        private val modelPackVerifier: ModelPackVerifierPort,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
    ) {
        open suspend operator fun invoke(
            assets: List<LocalModelAsset>,
            failedDownloadShas: Set<String> = emptySet(),
        ): Map<LocalModelId, LocalModelPresenceRow> {
            val capabilities = capabilityPort.getCapabilities()
            val failedShas = failedDownloadShas.mapTo(mutableSetOf()) { it.lowercase() }
            return assets.associateBy({ it.metadata.id }) { asset ->
                val presence =
                    suspendRunCatching {
                        modelPackVerifier.verifyStandalonePresence(asset, capabilities)
                    }.getOrElse { PackPresenceState.NEEDS_DOWNLOAD }
                LocalModelPresenceRow(
                    assetId = asset.metadata.id,
                    presence = presence,
                    hasFailedDownload = asset.metadata.sha256.lowercase() in failedShas,
                )
            }
        }
    }
