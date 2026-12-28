package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.outcomeFailureReason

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
internal fun Throwable?.genericOperationErrorType(): OperationErrorType = outcomeFailureReason().errorType

/**
 * Retry-outcome normalization (ENC-1294): expected (handled) failures
 * keep their typed reason; anything else becomes
 * [OperationErrorType.TRANSIENT_RETRY] so a scheduled retry never reads
 * as an exceptional failure. Shared by the retry outcome record and the
 * span marker so the two signals cannot disagree.
 */
internal fun OperationErrorType.expectedOrTransientRetry(): OperationErrorType =
    if (failureClass == FailureClassification.EXPECTED) this else OperationErrorType.TRANSIENT_RETRY
