package com.browntowndev.enclave.core.infrastructure.data.remote

internal fun callablePayloadMap(
    data: Any?,
    callableName: String,
): Map<*, *> =
    data as? Map<*, *>
        ?: throw IllegalStateException("$callableName returned a malformed response")

internal fun callableUrl(
    payload: Map<*, *>,
    callableName: String,
    urlKey: String,
): String {
    val url =
        payload[urlKey] as? String
            ?: throw IllegalStateException("$callableName response is missing '$urlKey'")
    require(url.isNotBlank()) { "$callableName response has a blank '$urlKey'" }
    return url
}
