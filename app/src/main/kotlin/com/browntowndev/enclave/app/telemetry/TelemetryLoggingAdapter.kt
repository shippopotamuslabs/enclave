package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.usecase.telemetry.EmitTelemetryExceptionUseCase
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sink-separated [LoggingPort] adapter (ENC-271): [error] delegates locally only
 * and never emits telemetry; [recordExceptionalFailure] is the sole path that
 * forwards to [EmitTelemetryExceptionUseCase.emitException] (the persisted exception
 * record) while preserving Crashlytics reporting through the internal logging
 * port when the user has opted in.
 */
@Singleton
class TelemetryLoggingAdapter
    @Inject
    constructor(
        @param:InternalTelemetryLogging private val delegate: LoggingPort,
        private val emitTelemetryExceptionUseCase: EmitTelemetryExceptionUseCase,
        private val errorTrackingGate: AutomaticErrorTrackingGate,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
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
        // It no longer persists an OTLP ExceptionRecord; exceptional failures are
        // recorded exactly once via recordExceptionalFailure at the boundary.
        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            delegate.error(tag, message, throwable)
        }

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            delegate.recordExceptionalFailure(tag, message, throwable)
            emitExceptionRecord(tag, message, throwable)
        }

        private fun emitExceptionRecord(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            applicationScope.launch {
                runCatching {
                    emitTelemetryExceptionUseCase.emitException(
                        ExceptionRecordFactory.create(
                            tag = tag,
                            message = message,
                            throwable = throwable,
                            classification = FailureClassification.EXCEPTIONAL,
                        ),
                    )
                }.onFailure { error ->
                    // ENC-315: a failed exception-record emit must not vanish silently.
                    delegate.warning(
                        "TelemetryLoggingAdapter",
                        "Failed to emit exception record: ${error.message}",
                    )
                }
            }
        }
    }
