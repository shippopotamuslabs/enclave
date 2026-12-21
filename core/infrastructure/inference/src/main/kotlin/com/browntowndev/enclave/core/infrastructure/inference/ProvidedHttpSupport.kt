package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Parsed `{error:{code,message}}` body of a failed Provided HTTP response. */
internal data class ProvidedHttpErrorInfo(
    val status: Int,
    val code: String,
    val message: String,
)

/**
 * Shared OkHttp execution and HTTP-error parsing for the Provided
 * clients (ENC-1148 inference, ENC-1155 usage): one cancellable
 * `execute` path and one status/code/message extraction, while each
 * client keeps its distinct result/error mapping and the inference
 * client's SSE streaming stays its own.
 */
internal object ProvidedHttpSupport {
    /**
     * Executes [call] on IO. Cancellation cancels the in-flight call
     * and unblocks `execute`; if resume loses a cancellation race the
     * [Response] is closed from the cancellation handler instead of
     * leaking the connection. Caller owns (and must close/use) the
     * returned response.
     */
    suspend fun executeCall(call: Call): Response =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine<Response> { cont ->
                cont.invokeOnCancellation { call.cancel() }
                try {
                    if (cont.isActive) {
                        val executed = call.execute()
                        cont.resume(executed) { runCatching { executed.close() } }
                    }
                } catch (e: Throwable) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }

    /** Executes [request] and reads the whole body as text: `code to body`. */
    suspend fun executeText(
        client: OkHttpClient,
        request: Request,
    ): Pair<Int, String> {
        val response = executeCall(client.newCall(request))
        return withContext(Dispatchers.IO) {
            response.use { resp -> resp.code to resp.body.string() }
        }
    }

    /** Reads (on IO) and parses the error info of a failed [response]. */
    suspend fun readErrorInfo(
        response: Response,
        loggingPort: LocalLoggingPort,
        tag: String,
    ): ProvidedHttpErrorInfo {
        val text =
            withContext(Dispatchers.IO) {
                try {
                    response.body.string()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    loggingPort.debug(tag, "Failed to read Provided error body: ${e.message}")
                    ""
                }
            }
        return parseErrorInfo(response.code, text, loggingPort, tag)
    }

    /** Parses `{error:{code,message}}` from an already-read error [body]. */
    fun parseErrorInfo(
        status: Int,
        body: String,
        loggingPort: LocalLoggingPort,
        tag: String,
    ): ProvidedHttpErrorInfo {
        if (body.isBlank()) return ProvidedHttpErrorInfo(status, "", "")
        val root = parseObject(body, loggingPort, tag)
        val error = root?.get("error") as? JsonObject
        return ProvidedHttpErrorInfo(
            status = status,
            code = (error?.get("code") as? JsonPrimitive)?.contentOrNull.orEmpty(),
            message = (error?.get("message") as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }

    fun parseObject(
        body: String,
        loggingPort: LocalLoggingPort,
        tag: String,
    ): JsonObject? =
        try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loggingPort.debug(tag, "Failed to parse Provided body: ${e.message}")
            null
        }
}
