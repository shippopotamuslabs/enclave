package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import java.util.UUID

internal const val LLAMA_STEER_PREFILL_OPERATION: String = "llama.steer.prefill"

internal suspend fun emitLlamaSteerPrefillFallback(emit: EmitOperationOutcomeUseCase?) {
    if (emit == null) return
    emit(
        OperationOutcome(
            eventId = TelemetryEventId(UUID.randomUUID().toString()),
            timestampMs = System.currentTimeMillis(),
            operationName = OperationName(LLAMA_STEER_PREFILL_OPERATION),
            outcome = OperationOutcomeKind.FAILURE,
            errorType = OperationErrorType.VALIDATION_FAILED,
            isTerminal = false,
        ),
    )
}
