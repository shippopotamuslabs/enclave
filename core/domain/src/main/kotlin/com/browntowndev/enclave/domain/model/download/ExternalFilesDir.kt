package com.browntowndev.enclave.domain.model.download

/**
 * Absolute path of the app-specific external files directory, as an opaque
 * typed handle (ENC-1024). Application code passes it between ports without
 * concatenating or slicing the raw string; only infrastructure unwraps [raw].
 */
@JvmInline
value class ExternalFilesDir(
    val raw: String,
) {
    init {
        require(raw.isNotBlank()) { "ExternalFilesDir cannot be blank" }
        require(raw.startsWith("/")) { "ExternalFilesDir must be an absolute path" }
    }
}
