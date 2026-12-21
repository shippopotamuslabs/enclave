package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.application.port.media.LiveVoiceSessionPort

data class LiveVoiceSessionOpenResult(
    val session: LiveVoiceSessionPort,
    val asset: LiveVoiceProviderAsset,
)
