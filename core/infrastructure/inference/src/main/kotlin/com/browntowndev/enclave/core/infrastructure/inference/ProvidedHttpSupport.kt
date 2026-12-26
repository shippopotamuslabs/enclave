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
) {
    val kind: ProvidedHttpErrorKind get() = ProvidedHttpErrorKind.from(status, code)
}

/**
 * Shared classification of a failed Provided HTTP response (ENC-1158):
 * one status/code → kind mapping for every Provided client, while each
 * client keeps its own outcome type. Checked in enum order — when a
 * status and a code disagree across kinds, the earlier kind wins
 * (401/`unauthenticated`, 402/`allowance_exhausted`,
 * `key_not_provisioned`, 403/`entitlement_required`,
 * 429/`rate_limited`, else upstream).
 */
internal enum class ProvidedHttpErrorKind {
    UNAUTHENTICATED,
    ALLOWANCE_EXHAUSTED,
    KEY_NOT_PROVISIONED,
    ENTITLEMENT_REQUIRED,
    RATE_LIMITED,
    UPSTREAM,
    ;

    companion object {
        fun from(
            status: Int,
            code: String,
        ): ProvidedHttpErrorKind =
            when {
                code == "unauthenticated" -> UNAUTHENTICATED
                code == "allowance_exceeded" || code == "allowance_exhausted" -> ALLOWANCE_EXHAUSTED
                code == "provided_key_not_provisioned" || code == "key_not_provisioned" -> KEY_NOT_PROVISIONED
                code == "entitlement_required" -> ENTITLEMENT_REQUIRED
                code == "rate_limited" -> RATE_LIMITED
                // Explicit non-gate code always wins over HTTP status (ENC-1145).
                code.isNotBlank() -> UPSTREAM
                status == HTTP_UNAUTHORIZED -> UNAUTHENTICATED
                status == HTTP_PAYMENT_REQUIRED -> ALLOWANCE_EXHAUSTED
                status == HTTP_FORBIDDEN -> ENTITLEMENT_REQUIRED
                status == HTTP_TOO_MANY_REQUESTS -> RATE_LIMITED
                else -> UPSTREAM
            }

        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_PAYMENT_REQUIRED = 402
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_TOO_MANY_REQUESTS = 429
    }
}

/**
 * Code-only error mapping shared by [ProvidedInferenceServiceImpl] and
 * [ByokProxyInferenceServiceImpl] (ENC-1145). HTTP [status] is carried only
 * for diagnostics on [ProvidedInferenceException.Upstream] and never drives
 * classification. Accepts legacy `allowance_exhausted` / `key_not_provisioned`
 * alongside the ENC-1145 names so rolling deploys cannot misclassify.
 */
internal fun mapProxyErrorByCode(
    status: Int,
    code: String,
    fallbackCode: String,
): ProvidedInferenceException =
    when (code) {
        "unauthenticated" -> ProvidedInferenceException.Unauthenticated()
        "entitlement_required" -> ProvidedInferenceException.EntitlementRequired(code)
        "allowance_exceeded", "allowance_exhausted" -> ProvidedInferenceException.AllowanceExhausted()
        "provided_key_not_provisioned", "key_not_provisioned" -> ProvidedInferenceException.KeyNotProvisioned()
        "rate_limited" -> ProvidedInferenceException.RateLimited()
        else -> ProvidedInferenceException.Upstream(status, code.ifBlank { fallbackCode })
    }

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
