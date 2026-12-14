package com.browntowndev.enclave.core.logging

/**
 * Outer-layer logging port (ENC-270: owned by :core:infrastructure:logging, never by
 * :core:domain). Sink separation (ENC-271, canon section 11): [error] is
 * local operational logging only; [recordExceptionalFailure] is the sole
 * path to the crash sink (Crashlytics), the single home for exceptional
 * failure records (ENC-672).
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

    /** Local operational log only: never reaches Crashlytics or OTLP exception records. */
    fun error(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    )

    /**
     * Boundary-only recording of an exceptional failure (CODE-STYLE-GOSPEL
     * sections 9-11, E2): called exactly once, by the boundary handler that
     * renders the failure, never by code that propagates it. Abstract on
     * purpose (ENC-271/Chomp): every implementation consciously chooses its
     * sink behavior instead of silently downgrading to local-only [error].
     * Production adapters route exceptional failures to the crash sink
     * (Crashlytics) from here; OTLP receives no exception record (ENC-672).
     */
    fun recordExceptionalFailure(
        tag: String,
        message: String,
        throwable: Throwable,
    )
}
