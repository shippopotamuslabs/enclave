package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import com.browntowndev.enclave.application.port.media.LiveVoicePort
import com.browntowndev.enclave.application.port.media.LiveVoiceSessionPort
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import javax.inject.Inject

/**
 * Live Voice is unavailable (ENC-1168): the direct provider realtime
 * sessions (`GeminiLiveSession`, `OpenAiRealtimeSession`) were deleted
 * under the proxy-everything end-state — the client calls no provider
 * APIs directly, and no relayed/on-device live-voice lane exists yet.
 * Session opens fail closed with a typed error that surfaces through
 * the existing `LiveVoiceSessionUseCase`/`LiveVoiceEvent.Error` flows;
 * there is no silent fallback to a direct provider call.
 */
class LiveVoicePortImpl
    @Inject
    constructor() : LiveVoicePort {
        override suspend fun openSession(
            asset: LiveVoiceProviderAsset,
            apiKey: String,
            tools: List<ToolDefinition>,
        ): Result<LiveVoiceSessionPort> =
            Result.failure(
                IllegalStateException(UNAVAILABLE_MESSAGE),
            )

        companion object {
            const val UNAVAILABLE_MESSAGE =
                "Live Voice is unavailable: direct provider sessions were removed (ENC-1168)."
        }
    }
