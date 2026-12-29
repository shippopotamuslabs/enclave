package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Composite [LoggingPort] adapter (ENC-271, ENC-672, ENC-281, ENC-1286): local
 * calls delegate to the internal [LocalLoggingPort]; [error] stays
 * local-only and never emits telemetry; [recordExceptionalFailure]
 * logs locally first, then delegates to [CrashBoundary] — the single home
 * for unexpected failure records in Crashlytics. The boundary applies the
 * consent gate, correlation mirroring, and scrubbing for egress. No OTLP
 * exception record is emitted from this adapter, and the graph stays
 * acyclic: the local adapter does not depend on the boundary.
 */
@Singleton
class TelemetryLoggingAdapter
    @Inject
    constructor(
        @param:InternalTelemetryLogging private val localLoggingPort: LocalLoggingPort,
        private val crashBoundary: CrashBoundary,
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

        // ENC-672/ENC-281/ENC-1286: local log first (scrubbed by the local
        // adapter), then CrashBoundary owns gate/scrub/Crashlytics egress.
        // No OTLP exception record or bare counter is emitted here.
        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
            correlationId: String?,
        ) {
            localLoggingPort.error(tag, message, throwable)
            crashBoundary.recordUnexpected(
                UnexpectedFailure(
                    site = BoundarySite.APP_SHELL,
                    operation = OperationName(tag),
                    reason = OperationErrorType.UNKNOWN,
                    throwable = throwable,
                    correlationId = correlationId?.takeIf { it.isNotBlank() }?.let { CorrelationId(it) },
                ),
            )
        }
    }
