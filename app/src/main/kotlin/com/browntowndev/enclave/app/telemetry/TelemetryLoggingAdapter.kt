package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local-only [LoggingPort] adapter (ENC-271, ENC-672, ENC-281, ENC-1288):
 * delegates every call to the internal [LocalLoggingPort] and never emits
 * telemetry or touches Crashlytics. Unexpected failures route directly
 * through `CrashBoundary` at outer boundaries.
 */
@Singleton
class TelemetryLoggingAdapter
    @Inject
    constructor(
        @param:InternalTelemetryLogging private val localLoggingPort: LocalLoggingPort,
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

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            localLoggingPort.error(tag, message, throwable)
        }
    }
