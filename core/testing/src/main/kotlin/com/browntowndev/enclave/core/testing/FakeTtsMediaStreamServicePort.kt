package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.media.TtsMediaStream
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import java.io.ByteArrayInputStream

/** Configurable [TtsMediaStreamServicePort] fake (ENC-266). */
class FakeTtsMediaStreamServicePort : TtsMediaStreamServicePort {
    var stream: TtsMediaStream =
        TtsMediaStream(mimeType = "audio/mpeg", length = 0L, stream = ByteArrayInputStream(ByteArray(0)))
    var failure: Throwable? = null
    val openCalls = mutableListOf<Triple<String, String, String?>>()

    override suspend fun openStream(
        text: String,
        voice: String,
        modelId: String?,
    ): TtsMediaStream {
        openCalls += Triple(text, voice, modelId)
        failure?.let { throw it }
        return stream
    }
}
