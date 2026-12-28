package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * ENC-1090: records one exceptional failure for a typed CAC failure at the
 * presentation boundary. NOT_CONFIGURED is a missing precondition, not a
 * bug, and stays unreported on the exceptional path. The diagnostic and
 * bounded error type ride the dev message and cause — never a raw HTTP
 * code, token or response body.
 *
 * ENC-1185: the EXPECTED variant records one expected outcome with caller
 * [userMessage] copy instead; the NOT_CONFIGURED guard stays scoped to the
 * exceptional path, so connect/disconnect failures record apart from
 * classification and copy only.
 */
// ENC-1185 (LongParameterList, 6 params): each parameter is a distinct field of the failure report contract (operation, label, diagnostic, error type, classification, user copy); grouping rejected: a holder would reintroduce the deleted per-surface indirection.
@Suppress("LongParameterList")
fun ViewModelErrorHandler.reportCacFailure(
    operationName: String,
    label: String,
    diagnostic: CacConnectionDiagnostic,
    errorType: OperationErrorType,
    classification: FailureClassification = FailureClassification.EXCEPTIONAL,
    userMessage: String = "",
) {
    if (classification == FailureClassification.EXCEPTIONAL && diagnostic == CacConnectionDiagnostic.NOT_CONFIGURED) return
    val devMessage = "$label: diagnostic=$diagnostic errorType=$errorType"
    val cause = IllegalStateException(devMessage)
    when (classification) {
        FailureClassification.EXCEPTIONAL ->
            handleExceptional(
                operationName = operationName,
                cause = cause,
                devMessage = devMessage,
                errorType = errorType,
            )
        FailureClassification.EXPECTED ->
            handleExpected(
                operationName = operationName,
                userMessage = userMessage,
                cause = cause,
                errorType = errorType,
                devMessage = devMessage,
            )
    }
}
