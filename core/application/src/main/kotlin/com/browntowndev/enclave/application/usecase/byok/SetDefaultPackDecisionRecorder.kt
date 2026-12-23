package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.resolveOptionalPackId
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort

internal class SetDefaultPackDecisionRecorder(
    private val optionalPackDecisionPort: OptionalPackDecisionPort,
    private val localModelRepository: LocalModelPort,
    private val resolveModelCatalog: ResolveModelCatalogUseCase,
) {
    internal suspend fun recordChosenPackDecision(localConfigId: LocalModelConfigurationId) {
        val packId = resolveOptionalPackIdForConfig(localConfigId) ?: return
        suspendRunCatching {
            optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.CHOSEN)
        }
    }

    internal suspend fun clearDeclinedPackDecision(localConfigId: LocalModelConfigurationId) {
        val packId = resolveOptionalPackIdForConfig(localConfigId) ?: return
        suspendRunCatching {
            if (optionalPackDecisionPort.getDecision(packId) == OptionalPackDecision.DECLINED) {
                optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.NOT_CHOSEN)
            }
        }
    }

    internal suspend fun resolveOptionalPackIdForConfig(localConfigId: LocalModelConfigurationId): String? {
        val asset = localModelRepository.getAssetByConfigId(localConfigId) ?: return null
        if (asset.metadata.requirement.isEssential) return null
        return resolveOptionalPackId(asset, resolveModelCatalog().getOrNull())
    }
}
