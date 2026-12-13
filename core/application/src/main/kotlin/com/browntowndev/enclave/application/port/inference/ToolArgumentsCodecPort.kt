package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.ToolParameters

/**
 * Port for encoding tool-argument JSON from plain domain params (ENC-686).
 *
 * Argument JSON is a wire format owned by the infrastructure tool-execution
 * layer, so application and inference code never hand-build it: they pass
 * the plain domain params across this port and the infrastructure adapter
 * (in :core:infrastructure:data, delegating to its DTO codec) owns the wire
 * shape. Decoding has no application/inference caller, so it stays on the
 * infrastructure codec used directly by the data-layer executors.
 */
interface ToolArgumentsCodecPort {
    fun encode(params: ToolParameters): String
}
