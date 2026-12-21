package com.browntowndev.enclave.core.logging

/**
 * Shared no-op [LoggingPort] for optional logging dependencies that default
 * to silence when no production adapter is supplied (ENC-792: replaces the
 * identical private copies that lived in the data-layer repositories).
 */
object NoOpLoggingPort : LoggingPort {
    override fun debug(
        tag: String,
        message: String,
    ) = Unit

    override fun info(
        tag: String,
        message: String,
    ) = Unit

    override fun warning(
        tag: String,
        message: String,
    ) = Unit

    override fun error(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) = Unit

    override fun recordExceptionalFailure(
        tag: String,
        message: String,
        throwable: Throwable,
        correlationId: String?,
    ) = Unit
}
