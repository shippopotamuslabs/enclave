package com.browntowndev.enclave.core.infrastructure.inference

import android.util.Log
import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local-only implementation of [LocalLoggingPort] that uses Android's
 * Log utility. Debug and info logs are gated on [BuildConfig.DEBUG],
 * and warning/error messages plus exception chains are scrubbed before
 * reaching logcat. Unexpected-failure egress (gate, scrub, Crashlytics)
 * is owned by `CrashBoundaryImpl` in `:app` (ENC-1286, ENC-1288); this
 * adapter is strictly local-only and retained until Slice 5 removes it.
 */
@Singleton
class AndroidLoggingAdapter
    @VisibleForTesting
    internal constructor(
        private val isDebug: Boolean,
    ) : LocalLoggingPort {
        @Inject
        constructor() : this(
            isDebug = BuildConfig.DEBUG,
        )

        override fun debug(
            tag: String,
            message: String,
        ) {
            if (!isDebug) return
            Log.d(tag, message)
        }

        override fun info(
            tag: String,
            message: String,
        ) {
            if (!isDebug) return
            Log.i(tag, message)
        }

        override fun warning(
            tag: String,
            message: String,
        ) {
            Log.w(tag, TelemetryPiiScrubber.scrub(message).orEmpty())
        }

        override fun warning(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            Log.w(
                tag,
                TelemetryPiiScrubber.scrub(message).orEmpty(),
                TelemetryPiiScrubber.sanitizeThrowable(throwable),
            )
        }

        // ENC-271 / ENC-1288: error() is local operational logging only. It
        // never reaches the crash sink; unexpected failures go directly
        // through CrashBoundary at outer boundaries.
        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            logLocally(tag, message, throwable)
        }

        private fun logLocally(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            val scrubbedMessage = TelemetryPiiScrubber.scrub(message).orEmpty()
            val sanitizedThrowable = throwable?.let(TelemetryPiiScrubber::sanitizeThrowable)
            Log.e(tag, scrubbedMessage, sanitizedThrowable)
        }
    }
