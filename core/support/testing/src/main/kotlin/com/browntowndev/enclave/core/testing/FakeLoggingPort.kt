package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.core.logging.LoggingPort

/** Recording [LoggingPort] fake (ENC-28). Keeps every call for assertions. */
class FakeLoggingPort : LoggingPort {
    data class ErrorCall(
        val tag: String,
        val message: String,
        val throwable: Throwable?,
        val correlationId: String? = null,
    )

    data class WarningCall(
        val tag: String,
        val message: String,
        val throwable: Throwable,
    )

    val debugCalls = mutableListOf<Pair<String, String>>()
    val infoCalls = mutableListOf<Pair<String, String>>()
    val warningCalls = mutableListOf<Pair<String, String>>()
    val warningWithThrowableCalls = mutableListOf<WarningCall>()
    val errorCalls = mutableListOf<ErrorCall>()
    val exceptionalCalls = mutableListOf<ErrorCall>()

    override fun debug(tag: String, message: String) {
        debugCalls += tag to message
    }

    override fun info(tag: String, message: String) {
        infoCalls += tag to message
    }

    override fun warning(tag: String, message: String) {
        warningCalls += tag to message
    }

    override fun warning(
        tag: String,
        message: String,
        throwable: Throwable,
    ) {
        warning(tag, message)
        warningWithThrowableCalls += WarningCall(tag, message, throwable)
    }

    override fun error(tag: String, message: String, throwable: Throwable?) {
        errorCalls += ErrorCall(tag, message, throwable)
    }

    override fun recordExceptionalFailure(tag: String, message: String, throwable: Throwable) {
        recordExceptionalFailure(tag, message, throwable, correlationId = null)
    }

    override fun recordExceptionalFailure(
        tag: String,
        message: String,
        throwable: Throwable,
        correlationId: String?,
    ) {
        exceptionalCalls += ErrorCall(tag, message, throwable, correlationId)
        error(tag, message, throwable)
    }
}
