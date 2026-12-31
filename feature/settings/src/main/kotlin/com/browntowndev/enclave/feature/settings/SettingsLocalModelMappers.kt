package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.ModelPackRole

internal fun localModelEditorSelectedAsset(
    refreshedSelected: LocalModelAssetUi?,
    configDraftLocalModelId: String?,
    localModels: List<LocalModelAssetUi>,
): LocalModelAssetUi? =
    refreshedSelected
        ?: configDraftLocalModelId
            ?.takeIf { it.isNotEmpty() }
            ?.let { id -> localModels.find { it.metadataId == id } }

internal fun localModelsExcludingPackUtilities(
    localAssets: List<LocalModelAsset>,
    modelPackRows: List<ModelPackSettingsRow>,
): List<LocalModelAsset> {
    val packMemberUtilityIdentities =
        modelPackRows
            .flatMap { row ->
                row.pack.members
                    .filter { it.role != ModelPackRole.DIFFUSION }
                    .mapNotNull { member ->
                        member.asset.metadata.utilityType?.let { utilityType ->
                            utilityType to member.asset.metadata.sha256
                        }
                    }
            }.toSet()
    return localAssets.filter { asset ->
        val utilityType = asset.metadata.utilityType ?: return@filter true
        (utilityType to asset.metadata.sha256) !in packMemberUtilityIdentities
    }
}
