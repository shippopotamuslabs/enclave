package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * Shared CAC-failure -> bounded telemetry error-type mapping (ENC-1466),
 * beside [catalogFailureErrorType] as the application-layer home for such
 * tables. Exhaustive over the sealed [CacRemoteException] hierarchy: a new
 * subtype fails compilation here instead of degrading silently. Non-CAC
 * throwables map to [OperationErrorType.UNKNOWN] (fails closed to
 * EXCEPTIONAL per the telemetry policy).
 */
fun cacFailureErrorType(error: CacRemoteException): OperationErrorType =
    when (error) {
        CacRemoteException.Unauthorized -> OperationErrorType.AUTH_UNAUTHENTICATED
        is CacRemoteException.Unreachable,
        is CacRemoteException.TransportIo,
        -> OperationErrorType.NETWORK_OFFLINE
        is CacRemoteException.DaemonError -> OperationErrorType.HTTP_5XX
        is CacRemoteException.SessionGone -> OperationErrorType.RESOURCE_NOT_FOUND
        CacRemoteException.InvalidUrl,
        CacRemoteException.NotMcpEndpoint,
        CacRemoteException.NotConfigured,
        -> OperationErrorType.VALIDATION_FAILED
    }

/** Throwable-typed overload: non-CAC failures degrade to UNKNOWN. */
fun cacFailureErrorType(error: Throwable): OperationErrorType =
    (error as? CacRemoteException)?.let(::cacFailureErrorType) ?: OperationErrorType.UNKNOWN
