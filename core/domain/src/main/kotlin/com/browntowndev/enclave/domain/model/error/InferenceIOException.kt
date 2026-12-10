package com.browntowndev.enclave.domain.model.error

/**
 * Thrown when an I/O error occurs during inference.
 * Domain error type for inference I/O failures (ENC-263: deliberately
 * NOT a java.io.IOException subtype, so no IO type crosses a port). The
 * agent loop catches this type and provider-specific subtypes
 * (e.g. InferenceNetworkException) via a single clause when desired;
 * the originating IO throwable is preserved as [cause].
 */
open class InferenceIOException(
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)
