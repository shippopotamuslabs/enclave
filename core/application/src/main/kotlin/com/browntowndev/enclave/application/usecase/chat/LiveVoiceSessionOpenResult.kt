package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.application.port.media.LiveVoiceSession

data class LiveVoiceSessionOpenResult(
    val session: LiveVoiceSession,
    val asset: LiveVoiceProviderAsset,
)
