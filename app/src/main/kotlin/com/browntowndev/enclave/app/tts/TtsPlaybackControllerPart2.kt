package com.browntowndev.enclave.app.tts

import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus

internal fun TtsPlaybackStatus.isTerminal(): Boolean =
    this is TtsPlaybackStatus.Completed ||
        this is TtsPlaybackStatus.Error ||
        this is TtsPlaybackStatus.Stopped
