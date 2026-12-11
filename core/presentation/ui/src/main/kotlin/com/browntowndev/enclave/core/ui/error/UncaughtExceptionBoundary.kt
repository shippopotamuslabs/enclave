package com.browntowndev.enclave.core.ui.error

import kotlinx.coroutines.CancellationException

/**
 * Last-resort boundary for exceptional failures that escape every structured
 * handler (canon section 11, ENC-311): records the failure exactly once with
 * its exceptional classification, then chains to the previously installed
 * default handler (e.g. Crashlytics fatal capture) so process teardown and
 * SDK capture proceed unchanged. Cancellation is not a failure: it records
 * nothing and still chains.
 */
class UncaughtExceptionBoundary(
    private val recordExceptionalFailure: (tag: String, message: String, throwable: Throwable) -> Unit,
    private val previousHandler: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(
        thread: Thread,
        throwable: Throwable,
    ) {
        if (throwable !is CancellationException) {
            runCatching {
                recordExceptionalFailure(TAG, "Uncaught exception on thread ${thread.name}", throwable)
            }
        }
        previousHandler?.uncaughtException(thread, throwable)
    }

    companion object {
        private const val TAG = "UncaughtExceptionBoundary"

        /** Installs the boundary once; re-installing returns the existing instance. */
        fun install(recordExceptionalFailure: (String, String, Throwable) -> Unit): UncaughtExceptionBoundary {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is UncaughtExceptionBoundary) return current
            val boundary = UncaughtExceptionBoundary(recordExceptionalFailure, current)
            Thread.setDefaultUncaughtExceptionHandler(boundary)
            return boundary
        }
    }
}
