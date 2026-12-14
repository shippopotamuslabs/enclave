package com.browntowndev.enclave.core.logging

/**
 * Local-only logging surface (ENC-281): debug/info/warning/error to the
 * local sink, with no exceptional-failure egress. The Android Log
 * adapter implements only this port; the telemetry router depends on it
 * directly for local warnings, which keeps the DI graph acyclic (the
 * composite [LoggingPort] adapter owns exceptional forwarding).
 */
interface LocalLoggingPort {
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
}
