package com.browntowndev.enclave.domain.model.cac

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * Typed outcome for CAC folded-state fetches (ENC-1425). Ports never throw
 * typed failures: blank input is [InvalidInput], an unbound chat or a gone
 * session is [NotFound], and transport/daemon failures are [Failure] with
 * the bounded [CacConnectionDiagnostic] taxonomy.
 */
sealed interface CacSessionStateResult<out T> {
    data class Success<out T>(
        val value: T,
    ) : CacSessionStateResult<T>

    data object InvalidInput : CacSessionStateResult<Nothing>

    data object NotFound : CacSessionStateResult<Nothing>

    /**
     * [errorType] is the bounded telemetry taxonomy mapped from the
     * daemon's HTTP status at the transport boundary; raw HTTP codes,
     * response bodies, and credentials never enter this type.
     */
    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
        val errorType: OperationErrorType = OperationErrorType.UNKNOWN,
    ) : CacSessionStateResult<Nothing>
}
