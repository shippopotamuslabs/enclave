package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import kotlinx.coroutines.flow.Flow

/** The four per-kind asset flows one reusable-credential lookup scans (ENC-1438 grouping). */
internal data class CredentialAssetFlows(
    val apiAssets: Flow<List<ApiModelAsset>>,
    val mediaAssets: Flow<List<MediaProviderAsset>>,
    val ttsAssets: Flow<List<TtsProviderAsset>>,
    val liveVoiceAssets: Flow<List<LiveVoiceProviderAsset>>,
)
