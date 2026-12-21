package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Composite [LoggingPort] adapter (ENC-271, ENC-672, ENC-281): local
 * calls delegate to the internal [LocalLoggingPort]; [error] stays
 * local-only and never emits telemetry; [recordExceptionalFailure]
 * logs locally first, then forwards raw values to
 * [ExceptionalFailurePort] (the telemetry router) — the single home
 * for exceptional failure records in Crashlytics. The router
 * re-applies the consent gate and scrubbing for egress. No OTLP
 * exception record is emitted from this adapter, and the graph stays
 * acyclic: the local adapter no longer depends on the router.
 */
@Singleton
class TelemetryLoggingAdapter
    @Inject
    constructor(
        @param:InternalTelemetryLogging private val localLoggingPort: LocalLoggingPort,
        private val exceptionalFailurePort: ExceptionalFailurePort,
    ) : LoggingPort {
        override fun debug(
            tag: String,
            message: String,
        ) {
            localLoggingPort.debug(tag, message)
        }

        override fun info(
            tag: String,
            message: String,
        ) {
            localLoggingPort.info(tag, message)
        }

        override fun warning(
            tag: String,
            message: String,
        ) {
            localLoggingPort.warning(tag, message)
        }

        override fun warning(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            localLoggingPort.warning(tag, message, throwable)
        }

        // ENC-271: error() is local-only (canon section 11: one home per class).
        // It never persists an OTLP exception record; exceptional failures are
        // recorded exactly once via recordExceptionalFailure at the boundary.
        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            localLoggingPort.error(tag, message, throwable)
        }

        // ENC-672/ENC-281: local log first (scrubbed by the local
        // adapter), then the router owns gate/scrub/Crashlytics egress.
        // No OTLP exception record is emitted and the router emits no
        // counter (callers' outcome emission owns the sanctioned bare
        // counter, ENC-840).
        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            recordExceptionalFailure(tag, message, throwable, correlationId = null)
        }

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
            correlationId: String?,
        ) {
            localLoggingPort.error(tag, message, throwable)
            exceptionalFailurePort.recordExceptionalFailure(tag, message, throwable, correlationId)
        }
    }
