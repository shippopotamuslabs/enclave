package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import javax.inject.Inject

class TtsProviderAssetUiMapper
    @Inject
    constructor() {
        fun map(
            asset: TtsProviderAsset,
            isDefault: Boolean,
        ): TtsProviderAssetUi =
            TtsProviderAssetUi(
                id = asset.id.value,
                displayName = asset.displayName,
                provider = asset.provider.toAssignmentUi(),
                voiceName = asset.voiceName,
                modelName = asset.modelName,
                baseUrl = asset.baseUrl,
                credentialAlias = asset.credentialAlias,
                useAsDefault = isDefault,
            )
    }
