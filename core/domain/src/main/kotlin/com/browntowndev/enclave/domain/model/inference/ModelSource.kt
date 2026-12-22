package com.browntowndev.enclave.domain.model.inference

/**
 * Enum representing the source of a model (local or API).
 */
enum class ModelSource {
    ON_DEVICE,
    API,

    /** Catalog model served through the Enclave inference proxy (ENC-1148); no BYOK credentials. */
    PROVIDED,
}
