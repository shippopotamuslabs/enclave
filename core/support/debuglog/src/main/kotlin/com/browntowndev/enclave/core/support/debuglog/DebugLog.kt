package com.browntowndev.enclave.core.support.debuglog

import android.util.Log
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber

/** Seam so unit tests can assert scrubbing and debug-gating without mocking Logcat. */
interface DebugLogSink {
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

internal object AndroidLogSink : DebugLogSink {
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
 * Marks the process-global [DebugLog] override seam as test-only.
 * Unit tests should prefer `RecordingDebugLogSink` / `withRecordingDebugLog`.
 */
@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message = "Test-only DebugLog seam. Use RecordingDebugLogSink / withRecordingDebugLog in unit tests.",
)
@Retention(AnnotationRetention.BINARY)
annotation class DebugLogTestApi

/**
 * Zero-DI local Logcat sink (ENC-1283).
 *
 * Scrubs tags, messages, and throwables via [TelemetryPiiScrubber] before writing
 * strictly to `android.util.Log`. Gates [d] and [i] on [BuildConfig.DEBUG]
 * (matching `AndroidLoggingAdapter`). Never uploads or forwards to remote sinks.
 */
object DebugLog {
    @Volatile
    private var sink: DebugLogSink = AndroidLogSink

    @Volatile
    private var isDebug: Boolean = BuildConfig.DEBUG

    /** Overrides the Logcat sink for unit tests and returns the previous sink. */
    @DebugLogTestApi
    fun setSinkForTesting(sink: DebugLogSink?): DebugLogSink {
        val previous = this.sink
        this.sink = sink ?: AndroidLogSink
        return previous
    }

    /** Overrides the debug gate for unit tests and returns the previous value. */
    @DebugLogTestApi
    fun setDebugForTesting(enabled: Boolean?): Boolean {
        val previous = isDebug
        isDebug = enabled ?: BuildConfig.DEBUG
        return previous
    }

    /** Restores default Logcat sink and build-configured debug gate after a unit test. */
    @DebugLogTestApi
    fun resetForTesting() {
        sink = AndroidLogSink
        isDebug = BuildConfig.DEBUG
    }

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
