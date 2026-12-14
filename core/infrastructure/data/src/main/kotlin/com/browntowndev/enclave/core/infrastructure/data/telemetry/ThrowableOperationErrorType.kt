package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * The causal chain of this throwable (this, then each cause), stopping
 * before any throwable already seen: a cyclic chain ends instead of
 * looping forever. Shared by every worker throwable classifier so cycle
 * handling cannot drift between copies (ENC-842).
 */
internal fun Throwable?.causeChain(): Sequence<Throwable> =
    sequence {
        var current = this@causeChain
        val seen = mutableSetOf<Throwable>()
        while (current != null && seen.add(current)) {
            yield(current)
            current = current.cause
        }
    }

/**
 * Generic throwable-to-[OperationErrorType] mapping for worker telemetry
 * (ENC-842): typed network/storage signals anywhere in the causal chain
 * win (timeout, offline/host/connect/socket, no-space IO), then the
 * first chain message carrying a generic "No space left" signal.
 * Anything else is [OperationErrorType.UNKNOWN]. Download-specific
 * message classification stays in `DownloadHttpErrors`.
 */
internal fun Throwable?.genericOperationErrorType(): OperationErrorType {
    for (current in causeChain()) {
        val typed =
            when (current) {
                is SocketTimeoutException -> OperationErrorType.NETWORK_TIMEOUT
                is UnknownHostException -> OperationErrorType.NETWORK_OFFLINE
                is ConnectException -> OperationErrorType.NETWORK_OFFLINE
                is SocketException -> OperationErrorType.NETWORK_OFFLINE
                is IOException ->
                    if (NO_SPACE_MESSAGE_MARKER in (current.message ?: "")) {
                        OperationErrorType.INSUFFICIENT_STORAGE
                    } else {
                        null
                    }
                else -> null
            }
        if (typed != null) return typed
    }
    return OperationErrorType.UNKNOWN
}

private const val NO_SPACE_MESSAGE_MARKER = "No space left"
