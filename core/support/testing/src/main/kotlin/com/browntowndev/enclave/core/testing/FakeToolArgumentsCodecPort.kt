package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.domain.model.inference.ToolParameters

/**
 * [ToolArgumentsCodecPort] fake (ENC-686). `encode` remembers the params it
 * was asked to encode and returns [encodeResult], so tests assert on the
 * recorded domain params instead of the wire JSON (whose shape is owned by
 * the infrastructure DTO codec and covered by its own tests).
 */
class FakeToolArgumentsCodecPort : ToolArgumentsCodecPort {
    val encodedParams = mutableListOf<ToolParameters>()
    var encodeResult: String = FAKE_JSON

    override fun encode(params: ToolParameters): String {
        encodedParams += params
        return encodeResult
    }

    private companion object {
        const val FAKE_JSON = "fake-tool-arguments-json"
    }
}
