package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.usecase.share.ShareFailureException
import com.browntowndev.enclave.application.usecase.share.ShareFailureKind
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryFailureErrorType
import com.browntowndev.enclave.core.ui.error.localSignalFailureErrorType
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Chat failure error type (ENC-1184): provider/catalog causes keep the shared
 * discovery mapping (one home in :core:presentation:ui); CAC and share causes
 * map by their typed subtype; typed local signals map directly; everything else
 * falls back to the concrete HTTP_5XX bucket (same no-generic-bucket rule as
 * discovery) so no in-scope site emits UNKNOWN. Typed network/storage signals
 * delegate to the shared domain table so classifiers cannot drift.
 */
internal fun chatFailureErrorType(cause: Throwable): OperationErrorType =
    when (cause) {
        is ApiModelCatalogException, is ProvidedInferenceException -> discoveryFailureErrorType(cause)
        is CacRemoteException -> cacRemoteErrorType(cause)
        is ShareFailureException -> shareFailureErrorType(cause)
        is ActiveModelConfigurationDecryptException -> OperationErrorType.AUTH_UNAUTHENTICATED
        else -> localSignalFailureErrorType(cause)
    }

private fun cacRemoteErrorType(cause: CacRemoteException): OperationErrorType =
    when (cause) {
        is CacRemoteException.Unauthorized -> OperationErrorType.AUTH_UNAUTHENTICATED
        is CacRemoteException.NotConfigured, is CacRemoteException.SessionGone ->
            OperationErrorType.RESOURCE_NOT_FOUND
        is CacRemoteException.InvalidUrl -> OperationErrorType.VALIDATION_FAILED
        is CacRemoteException.Unreachable -> OperationErrorType.NETWORK_OFFLINE
        is CacRemoteException.TransportIo ->
            typedSignalOperationErrorType(cause.cause) ?: OperationErrorType.HTTP_5XX
        is CacRemoteException.NotMcpEndpoint -> OperationErrorType.HTTP_4XX
        is CacRemoteException.DaemonError -> OperationErrorType.HTTP_5XX
    }

private fun shareFailureErrorType(cause: ShareFailureException): OperationErrorType =
    when (cause.kind) {
        ShareFailureKind.SIGN_IN_REQUIRED -> OperationErrorType.AUTH_UNAUTHENTICATED
        ShareFailureKind.MESSAGE_NOT_FOUND -> OperationErrorType.RESOURCE_NOT_FOUND
        ShareFailureKind.NETWORK ->
            typedSignalOperationErrorType(cause.cause) ?: OperationErrorType.NETWORK_OFFLINE
        ShareFailureKind.GENERIC ->
            typedSignalOperationErrorType(cause.cause) ?: OperationErrorType.HTTP_5XX
    }

/**
 * Chat-scoped launch handler (ENC-1184): binds [chatFailureErrorType] in one
 * call so omitting the wiring inside Chat is impossible. Classification stays
 * caller-chosen: expected by default; Live Voice launchers keep EXCEPTIONAL.
 */
internal fun ViewModelErrorHandler.chatCoroutineExceptionHandler(
    operationName: String,
    devMessage: String,
    userMessage: String,
    classification: FailureClassification = FailureClassification.EXPECTED,
): CoroutineExceptionHandler =
    coroutineExceptionHandler(
        operationName = operationName,
        devMessage = devMessage,
        userMessage = userMessage,
        classification = classification,
        errorTypeForCause = ::chatFailureErrorType,
    )

/**
 * Direct Chat failure report (ENC-1184): EXPECTED with the mapped type and
 * bounded devMessage. Pass [errorType] explicitly only when the type must be
 * derived from a different throwable than the recorded [cause] (share failures);
 * null devMessage keeps the handler default (the cause's message).
 */
internal fun ViewModelErrorHandler.handleChatFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable,
    devMessage: String?,
    errorType: OperationErrorType? = null,
) {
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = errorType ?: chatFailureErrorType(cause),
        devMessage = devMessage,
    )
}

internal fun ViewModelErrorHandler.handleGitHubBrowserOpenFailed(
    operationName: String,
    label: String,
    error: Exception,
): String {
    val devMessage = "$label (${error.javaClass.simpleName})"
    handleChatFailure(
        operationName = operationName,
        userMessage = GITHUB_CONNECT_FAILED_COPY,
        cause = error,
        devMessage = devMessage,
    )
    return devMessage
}

/**
 * Direct Chat exceptional report (ENC-1184): keeps the caller's EXCEPTIONAL
 * judgement (Live Voice launchers, CAC exceptional branches) and adds the
 * mapped type so the site no longer emits UNKNOWN.
 */
internal fun ViewModelErrorHandler.handleChatExceptionalFailure(
    operationName: String,
    cause: Throwable,
    devMessage: String,
) {
    handleExceptional(
        operationName = operationName,
        cause = cause,
        errorType = chatFailureErrorType(cause),
        devMessage = devMessage,
    )
}
