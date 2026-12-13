package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import javax.inject.Inject

class MediaProviderAssetUiMapper
    @Inject
    constructor() {
        fun map(
            asset: MediaProviderAsset,
            isDefault: Boolean,
        ): MediaProviderAssetUi =
            MediaProviderAssetUi(
                id = asset.id.value,
                displayName = asset.displayName,
                provider = asset.provider.toAssignmentUi(),
                capability = asset.capability.toAssignmentUi(),
                tasks = asset.tasks.map { it.toAssignmentUi() }.toSet(),
                modelName = asset.modelName ?: "",
                baseUrl = asset.baseUrl,
                credentialAlias = asset.credentialAlias,
                useAsDefault = isDefault,
            )
    }
