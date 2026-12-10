package com.browntowndev.enclave.core.infrastructure.inference

import okhttp3.Request
import okio.Buffer

internal fun Request.bodyString(): String {
    val buffer = Buffer()
    body?.writeTo(buffer)
    return buffer.readUtf8()
}
