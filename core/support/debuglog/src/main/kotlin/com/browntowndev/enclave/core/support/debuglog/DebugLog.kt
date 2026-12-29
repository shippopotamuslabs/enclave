package com.browntowndev.enclave.core.support.debuglog

import android.util.Log
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber

/**
 * Zero-DI local Logcat sink (ENC-1283).
 *
 * Scrubs all messages and throwables via [TelemetryPiiScrubber] before writing
 * strictly to `android.util.Log`. Never uploads or forwards to remote sinks.
 */
object DebugLog {
    fun d(
        tag: String,
        message: String,
    ) {
        val scrubbed = TelemetryPiiScrubber.scrub(message).orEmpty()
        writeSafely { Log.d(tag, scrubbed) }
    }

    fun i(
        tag: String,
        message: String,
    ) {
        val scrubbed = TelemetryPiiScrubber.scrub(message).orEmpty()
        writeSafely { Log.i(tag, scrubbed) }
    }

    fun w(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        val scrubbed = TelemetryPiiScrubber.scrub(message).orEmpty()
        val sanitized = throwable?.let(TelemetryPiiScrubber::sanitizeThrowable)
        writeSafely {
            if (sanitized != null) {
                Log.w(tag, scrubbed, sanitized)
            } else {
                Log.w(tag, scrubbed)
            }
        }
    }

    fun e(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        val scrubbed = TelemetryPiiScrubber.scrub(message).orEmpty()
        val sanitized = throwable?.let(TelemetryPiiScrubber::sanitizeThrowable)
        writeSafely {
            if (sanitized != null) {
                Log.e(tag, scrubbed, sanitized)
            } else {
                Log.e(tag, scrubbed)
            }
        }
    }

    private inline fun writeSafely(block: () -> Unit) {
        try {
            block()
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests throws "Method ... not mocked".
        }
    }
}
