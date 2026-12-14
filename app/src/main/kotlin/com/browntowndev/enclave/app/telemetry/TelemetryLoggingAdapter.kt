package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sink-separated [LoggingPort] adapter (ENC-271, ENC-672): [error] delegates
 * locally only and never emits telemetry; [recordExceptionalFailure] delegates
 * to the internal logging port, whose Crashlytics leg (gated by
 * `AutomaticErrorTrackingGate`) is the single home for exceptional failure
 * records. No OTLP `ExceptionRecord` is emitted from this adapter.
 */
@Singleton
class TelemetryLoggingAdapter
    @Inject
    constructor(
        @param:InternalTelemetryLogging private val delegate: LoggingPort,
    ) : LoggingPort {
        override fun debug(
            tag: String,
            message: String,
        ) {
            delegate.debug(tag, message)
        }

        override fun info(
            tag: String,
            message: String,
        ) {
            delegate.info(tag, message)
        }

        override fun warning(
            tag: String,
            message: String,
        ) {
            delegate.warning(tag, message)
        }

        override fun warning(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            delegate.warning(tag, message, throwable)
        }

        // ENC-271: error() is local-only (canon section 11: one home per class).
        // It never persists an OTLP ExceptionRecord; exceptional failures are
        // recorded exactly once via recordExceptionalFailure at the boundary.
        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            delegate.error(tag, message, throwable)
        }

        // ENC-672: Crashlytics via the delegate is the single home for
        // exceptional failures. The former OTLP ExceptionRecord fan-out
        // is removed; OTel gets at most a bare counter, landing with
        // ENC-840/ENC-281.
        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            delegate.recordExceptionalFailure(tag, message, throwable)
        }
    }
