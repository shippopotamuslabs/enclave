package com.browntowndev.enclave.domain.model.download

/**
 * A single model file name (no directory components), as an opaque typed
 * handle (ENC-1024). Ports construct and return it; application code passes
 * it opaquely and only infrastructure unwraps [raw].
 */
@JvmInline
value class ModelFileName(
    val raw: String,
) {
    init {
        require(raw.isNotBlank()) { "ModelFileName cannot be blank" }
        require(raw != "." && raw != "..") { "ModelFileName cannot be a directory component" }
        require(!raw.contains('/') && !raw.contains('\\')) {
            "ModelFileName cannot contain directory separators"
        }
    }
}
