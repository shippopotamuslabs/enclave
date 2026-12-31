package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset

/** Asset rosters one auto-assign pass picks and validates against. */
internal data class AutoAssignRoster(
    val localAssets: List<LocalModelAsset>,
    val apiAssets: List<ApiModelAsset>,
    val ttsProviders: List<TtsProviderAsset>,
    val mediaProviders: List<MediaProviderAsset>,
    val capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
)
