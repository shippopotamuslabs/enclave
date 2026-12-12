package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.media.VoiceChatAudioRoutePort
import javax.inject.Inject

/** Thin boundary over voice-chat audio routing (ENC-651). */
open class VoiceChatAudioRouteUseCase
    @Inject
    constructor(
        private val voiceChatAudioRoute: VoiceChatAudioRoutePort,
    ) {
        open fun activateSpeakerphone() = voiceChatAudioRoute.activateSpeakerphone()

        open fun deactivateSpeakerphone() = voiceChatAudioRoute.deactivateSpeakerphone()
    }
