package com.browntowndev.enclave.core.crashboundary

import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName

/**
 * Approved outer-boundary sites permitted to record unexpected failures
 * through [CrashBoundary] (ENC-1283).
 */
enum class BoundarySite(
    val code: String,
) {
    VIEW_MODEL("view_model"),
    WORKER("worker"),
    GLOBAL_HANDLER("global_handler"),
    APP_SHELL("app_shell"),
    IMAGE_LOADER("image_loader"),
    INFERENCE_SERVICE("inference_service"),
    BACKGROUND_SERVICE("background_service"),
}

/**
 * Payload for an unexpected failure at an outer [BoundarySite].
 * Rejects [FailureClassification.EXPECTED] reasons at construction.
 */
data class UnexpectedFailure(
    val site: BoundarySite,
    val operation: OperationName,
    val reason: OperationErrorType,
    val throwable: Throwable,
    val correlationId: CorrelationId? = null,
) {
    init {
        require(reason.failureClass == FailureClassification.EXCEPTIONAL) {
            "UnexpectedFailure requires an EXCEPTIONAL reason, got $reason"
        }
    }
}

/**
 * Dedicated boundary contract for unexpected/exceptional failures (ENC-1283).
 * Must never be depended upon by `:core:domain` or `:core:infrastructure:data`.
 */
interface CrashBoundary {
    fun recordUnexpected(failure: UnexpectedFailure)
}
