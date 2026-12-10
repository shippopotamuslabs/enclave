package com.browntowndev.enclave.domain.model.error

/**
 * Translated provider/network failure raised by infrastructure adapters
 * at the port boundary (ENC-263). Wraps platform/provider exceptions
 * (OkHttp IOExceptions, Firebase exceptions) so no SDK/IO exception type
 * crosses a port; the original throwable is preserved as [cause] and the
 * original message is preserved for user-facing mapping.
 */
class UpstreamProviderException(
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)
