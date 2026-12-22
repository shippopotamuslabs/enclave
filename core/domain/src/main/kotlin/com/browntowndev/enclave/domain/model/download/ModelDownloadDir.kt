package com.browntowndev.enclave.domain.model.download

/**
 * Absolute path of the model download directory (`models/` under the external
 * files dir), as an opaque typed handle (ENC-1024). Application code passes
 * it to download ports without joining file names onto the raw string; only
 * infrastructure unwraps [raw].
 */
@JvmInline
value class ModelDownloadDir(
    val raw: String,
) {
    init {
        require(raw.isNotBlank()) { "ModelDownloadDir cannot be blank" }
        require(raw.startsWith("/")) { "ModelDownloadDir must be an absolute path" }
    }
}
