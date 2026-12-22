package com.browntowndev.enclave.domain.model.download

/**
 * Absolute on-disk path of a downloaded model file or an extracted model
 * package directory, as an opaque typed handle (ENC-1024). Ports construct
 * and return it; application code passes it opaquely and only
 * infrastructure unwraps [raw].
 */
@JvmInline
value class DownloadedModelPath(
    val raw: String,
) {
    init {
        require(raw.isNotBlank()) { "DownloadedModelPath cannot be blank" }
        require(raw.startsWith("/")) { "DownloadedModelPath must be an absolute path" }
    }
}
