package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.support.debuglog.DebugLogSink
import com.browntowndev.enclave.core.support.debuglog.DebugLogTestApi
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Thread-safe recording [DebugLogSink] for unit tests that assert scrubbed local
 * Logcat emissions through [DebugLog]. Prefer [withRecordingDebugLog] so prior
 * sink and debug-gate state is restored after the block.
 */
class RecordingDebugLogSink : DebugLogSink {
    val debugCalls: MutableList<Pair<String, String>> = CopyOnWriteArrayList()
    val infoCalls: MutableList<Pair<String, String>> = CopyOnWriteArrayList()
    val warningCalls: MutableList<Pair<String, String>> = CopyOnWriteArrayList()
    val warningWithThrowableCalls: MutableList<ThrowableCall> = CopyOnWriteArrayList()
    val errorCalls: MutableList<Pair<String, String>> = CopyOnWriteArrayList()
    val errorWithThrowableCalls: MutableList<ThrowableCall> = CopyOnWriteArrayList()

    data class ThrowableCall(
        val tag: String,
        val message: String,
        val throwable: Throwable,
    )

    override fun d(
        tag: String,
        message: String,
    ) {
        debugCalls += tag to message
    }

    override fun i(
        tag: String,
        message: String,
    ) {
        infoCalls += tag to message
    }

    override fun w(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        warningCalls += tag to message
        if (throwable != null) {
            warningWithThrowableCalls += ThrowableCall(tag, message, throwable)
        }
    }

    override fun e(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        errorCalls += tag to message
        if (throwable != null) {
            errorWithThrowableCalls += ThrowableCall(tag, message, throwable)
        }
    }

    fun clear() {
        debugCalls.clear()
        infoCalls.clear()
        warningCalls.clear()
        warningWithThrowableCalls.clear()
        errorCalls.clear()
        errorWithThrowableCalls.clear()
    }
}

@PublishedApi
internal data class DebugLogState(
    val previousSink: DebugLogSink,
    val previousDebug: Boolean,
)

@PublishedApi
@OptIn(DebugLogTestApi::class)
internal fun installRecordingDebugLog(
    sink: RecordingDebugLogSink,
    isDebug: Boolean,
): DebugLogState {
    val previousSink = DebugLog.setSinkForTesting(sink)
    val previousDebug = DebugLog.setDebugForTesting(isDebug)
    return DebugLogState(previousSink = previousSink, previousDebug = previousDebug)
}

@PublishedApi
@OptIn(DebugLogTestApi::class)
internal fun restoreDebugLog(state: DebugLogState) {
    DebugLog.setSinkForTesting(state.previousSink)
    DebugLog.setDebugForTesting(state.previousDebug)
}

/**
 * Installs a fresh [RecordingDebugLogSink] for [block] and restores the previous
 * [DebugLog] sink and debug flag afterwards. Inline so both regular and suspending
 * lambdas share one helper.
 */
inline fun <T> withRecordingDebugLog(
    isDebug: Boolean = true,
    block: (RecordingDebugLogSink) -> T,
): T {
    val sink = RecordingDebugLogSink()
    val state = installRecordingDebugLog(sink = sink, isDebug = isDebug)
    return try {
        block(sink)
    } finally {
        restoreDebugLog(state)
    }
}
