package com.browntowndev.enclave.core.support.debuglog

import android.util.Log
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber

/** Internal seam so unit tests can assert scrubbing and debug-gating without mocking Logcat. */
internal interface LogSink {
    fun d(
        tag: String,
        message: String,
    )

    fun i(
        tag: String,
        message: String,
    )

    fun w(
        tag: String,
        message: String,
        throwable: Throwable?,
    )

    fun e(
        tag: String,
        message: String,
        throwable: Throwable?,
    )
}

internal object AndroidLogSink : LogSink {
    override fun d(
        tag: String,
        message: String,
    ) {
        Log.d(tag, message)
    }

    override fun i(
        tag: String,
        message: String,
    ) {
        Log.i(tag, message)
    }

    override fun w(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        if (throwable != null) {
            Log.w(tag, message, throwable)
        } else {
            Log.w(tag, message)
        }
    }

    override fun e(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        if (throwable != null) {
            Log.e(tag, message, throwable)
        } else {
            Log.e(tag, message)
        }
    }
}

/**
 * Zero-DI local Logcat sink (ENC-1283).
 *
 * Scrubs tags, messages, and throwables via [TelemetryPiiScrubber] before writing
 * strictly to `android.util.Log`. Gates [d] and [i] on [BuildConfig.DEBUG]
 * (matching `AndroidLoggingAdapter`). Never uploads or forwards to remote sinks.
 */
object DebugLog {
    @Volatile
    internal var sink: LogSink = AndroidLogSink

    @Volatile
    internal var isDebug: Boolean = BuildConfig.DEBUG

    fun d(
        tag: String,
        message: String,
    ) {
        if (!isDebug) return
        sink.d(scrubText(tag), scrubText(message))
    }

    fun i(
        tag: String,
        message: String,
    ) {
        if (!isDebug) return
        sink.i(scrubText(tag), scrubText(message))
    }

    fun w(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        sink.w(scrubText(tag), scrubText(message), throwable?.let(TelemetryPiiScrubber::sanitizeThrowable))
    }

    fun e(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        sink.e(scrubText(tag), scrubText(message), throwable?.let(TelemetryPiiScrubber::sanitizeThrowable))
    }

    private fun scrubText(value: String): String = TelemetryPiiScrubber.scrub(value).orEmpty()
}
