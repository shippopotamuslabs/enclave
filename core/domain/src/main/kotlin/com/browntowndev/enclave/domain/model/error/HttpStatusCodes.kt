package com.browntowndev.enclave.domain.model.error

/** Shared HTTP status codes (domain module): the one canonical owner for status numbers used by error subtypes, telemetry mapping, and transport heuristics. */
object HttpStatusCodes {
    const val BAD_REQUEST = 400
    const val UNAUTHORIZED = 401
    const val PAYMENT_REQUIRED = 402
    const val FORBIDDEN = 403
    const val NOT_FOUND = 404
    const val REQUEST_TIMEOUT = 408
    const val TOO_MANY_REQUESTS = 429
    const val BAD_GATEWAY = 502
    const val SERVICE_UNAVAILABLE = 503
    const val GATEWAY_TIMEOUT = 504
    const val CLIENT_ERROR_MIN = 400
    const val CLIENT_ERROR_MAX = 499
    const val SERVER_ERROR_MIN = 500
    const val SERVER_ERROR_MAX = 599
}
