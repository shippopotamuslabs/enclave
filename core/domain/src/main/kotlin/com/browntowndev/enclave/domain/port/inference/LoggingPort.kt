package com.browntowndev.enclave.domain.port.inference

/**
 * Domain port for logging operations.
 * Implementations can use Android Log, console, file logging, or any other logging mechanism.
 * This abstraction allows domain code to log without depending on Android SDK.
 */
interface LoggingPort {
    fun debug(
        tag: String,
        message: String,
    )

    fun info(
        tag: String,
        message: String,
    )

    fun warning(
        tag: String,
        message: String,
    )

    fun warning(
        tag: String,
        message: String,
        throwable: Throwable,
    ) {
        warning(tag, "$message\n${throwable.stackTraceToString()}")
    }

    fun error(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    )

    /**
     * Boundary-only recording of an exceptional failure (CODE-STYLE-GOSPEL
     * sections 9-11, E2): called exactly once, by the boundary handler that
     * renders the failure, never by code that propagates it. Default
     * delegates to [error] for implementations that do not distinguish sinks;
     * production adapters route exceptional failures to the crash sink and
     * the persisted exception record from here.
     */
    fun recordExceptionalFailure(
        tag: String,
        message: String,
        throwable: Throwable,
    ) {
        error(tag, message, throwable)
    }
}
