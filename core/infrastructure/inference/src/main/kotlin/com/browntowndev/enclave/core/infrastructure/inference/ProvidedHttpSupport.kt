package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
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
    /** Server `Retry-After` header in milliseconds (ENC-1191); null when absent or unparsable. */
    val retryAfterMs: Long? = null,
    val rateLimitSource: String? = null,
) {
    val kind: ProvidedHttpErrorKind get() = ProvidedHttpErrorKind.from(status, code)
}

/**
 * Shared classification of a failed Provided HTTP response (ENC-1145 / ENC-1158):
 * explicit server error codes always win over HTTP status (`unauthenticated`,
 * `allowance_exceeded`/`allowance_exhausted`,
 * `provided_key_not_provisioned`/`key_not_provisioned`, `entitlement_required`,
 * `rate_limited`, else `UPSTREAM`). Only when `code` is blank (e.g., empty or
 * non-JSON error page) do non-chat sibling clients fall back to HTTP status.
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
        fun fromCode(code: String): ProvidedHttpErrorKind? =
            when (code) {
                "unauthenticated" -> UNAUTHENTICATED
                "allowance_exceeded", "allowance_exhausted" -> ALLOWANCE_EXHAUSTED
                "provided_key_not_provisioned", "key_not_provisioned" -> KEY_NOT_PROVISIONED
                "entitlement_required" -> ENTITLEMENT_REQUIRED
                "rate_limited" -> RATE_LIMITED
                else -> null
            }

        fun from(
            status: Int,
            code: String,
        ): ProvidedHttpErrorKind {
            fromCode(code)?.let { return it }
            // Explicit non-gate code always wins over HTTP status (ENC-1145).
            if (code.isNotBlank()) return UPSTREAM
            return when (status) {
                HTTP_UNAUTHORIZED -> UNAUTHENTICATED
                HTTP_PAYMENT_REQUIRED -> ALLOWANCE_EXHAUSTED
                HTTP_FORBIDDEN -> ENTITLEMENT_REQUIRED
                HTTP_TOO_MANY_REQUESTS -> RATE_LIMITED
                else -> UPSTREAM
            }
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
 * classification. Provided-only billing/key codes are only mapped when
 * [includeProvidedOnlyCodes] is true so BYOK responses never trigger Enclave
 * Cloud plan or provisioning copy.
 */
internal fun mapProxyErrorByCode(
    status: Int,
    code: String,
    fallbackCode: String,
    includeProvidedOnlyCodes: Boolean,
    retryAfterMs: Long? = null,
): ProvidedInferenceException {
    val kind = ProvidedHttpErrorKind.fromCode(code)
    return when (kind) {
        ProvidedHttpErrorKind.UNAUTHENTICATED -> ProvidedInferenceException.Unauthenticated()
        ProvidedHttpErrorKind.ENTITLEMENT_REQUIRED -> ProvidedInferenceException.EntitlementRequired(code)
        ProvidedHttpErrorKind.RATE_LIMITED -> ProvidedInferenceException.RateLimited(retryAfterMs = retryAfterMs)
        ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED ->
            if (includeProvidedOnlyCodes) {
                ProvidedInferenceException.AllowanceExhausted()
            } else {
                ProvidedInferenceException.Upstream(status, code, retryAfterMs = retryAfterMs)
            }
        ProvidedHttpErrorKind.KEY_NOT_PROVISIONED ->
            if (includeProvidedOnlyCodes) {
                ProvidedInferenceException.KeyNotProvisioned()
            } else {
                ProvidedInferenceException.Upstream(status, code, retryAfterMs = retryAfterMs)
            }
        ProvidedHttpErrorKind.UPSTREAM, null ->
            ProvidedInferenceException.Upstream(status, code.ifBlank { fallbackCode }, retryAfterMs = retryAfterMs)
    }
}

/**
 * Parses a `Retry-After` header value (ENC-1191): delay-seconds or an
 * HTTP-date. Returns milliseconds until the delay/date, or null when the
 * value is blank or unparsable. The credit cap lives in the retry policy
 * (agent_core), not here.
 */
internal fun parseRetryAfterMs(
    value: String?,
    nowMs: Long = System.currentTimeMillis(),
): Long? {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    trimmed.toLongOrNull()?.let { seconds ->
        // Saturate before multiplying so a huge header cannot wrap negative.
        return seconds.takeIf { it >= 0 }?.coerceAtMost(Long.MAX_VALUE / 1_000L)?.times(1_000L)
    }
    return parseHttpDateMs(trimmed)?.let { (it - nowMs).coerceAtLeast(0L) }
}

private val RFC850_REGEX =
    Regex("""^([A-Za-z]+),\s*(\d{2})-([A-Za-z]{3})-(\d{2})\s+(\d{2}):(\d{2}):(\d{2})\s+GMT$""")
private val ASCTIME_REGEX =
    Regex("""^[A-Za-z]{3}\s+([A-Za-z]{3})\s+(\d{1,2})\s+(\d{2}):(\d{2}):(\d{2})\s+(\d{4})$""")
private const val RFC850_YEAR_PIVOT = 70
private const val RFC850_CENTURY_1900 = 1900
private const val RFC850_CENTURY_2000 = 2000

/** RFC 9110 HTTP-date forms: IMF-fixdate, RFC 850, and asctime. */
private fun parseHttpDateMs(value: String): Long? {
    val utc = java.time.ZoneOffset.UTC
    val locale = java.util.Locale.US
    fun parseWith(
        text: String,
        pattern: String,
    ): Long? =
        try {
            java.time.ZonedDateTime
                .parse(
                    text,
                    java.time.format.DateTimeFormatter.ofPattern(pattern, locale).withZone(utc),
                ).toInstant()
                .toEpochMilli()
        } catch (e: java.time.format.DateTimeParseException) {
            null
        }
    try {
        return java.time.ZonedDateTime
            .parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            .toInstant()
            .toEpochMilli()
    } catch (e: java.time.format.DateTimeParseException) {
        // fall through to the other RFC 9110 forms
    }
    RFC850_REGEX.matchEntire(value)?.let { match ->
        val yy = match.groupValues[4].toInt()
        val year = if (yy < RFC850_YEAR_PIVOT) RFC850_CENTURY_2000 + yy else RFC850_CENTURY_1900 + yy
        val normalized =
            "${match.groupValues[1]}, ${match.groupValues[2]}-${match.groupValues[3]}-$year " +
                "${match.groupValues[5]}:${match.groupValues[6]}:${match.groupValues[7]} GMT"
        parseWith(normalized, "EEEE, dd-MMM-yyyy HH:mm:ss 'GMT'")?.let { return it }
    }
    ASCTIME_REGEX.matchEntire(value)?.let { match ->
        val normalized =
            "${match.groupValues[1]} ${match.groupValues[2]} ${match.groupValues[3]}:" +
                "${match.groupValues[4]}:${match.groupValues[5]} ${match.groupValues[6]}"
        parseWith(normalized, "MMM d HH:mm:ss yyyy")?.let { return it }
    }
    return null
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

    /** Executes [request], returning body text on 2xx or parsed error info (including `Retry-After`) otherwise. */
    suspend fun executeTextOrError(
        client: OkHttpClient,
        request: Request,
        tag: String,
    ): Pair<String?, ProvidedHttpErrorInfo?> {
        val response = executeCall(client.newCall(request))
        return withContext(Dispatchers.IO) {
            response.use { resp ->
                if (resp.isSuccessful) {
                    resp.body.string() to null
                } else {
                    null to readErrorInfo(resp, tag)
                }
            }
        }
    }

    /** Reads (on IO) and parses the error info of a failed [response]. */
    suspend fun readErrorInfo(
        response: Response,
        tag: String,
    ): ProvidedHttpErrorInfo {
        val text =
            withContext(Dispatchers.IO) {
                try {
                    response.body.string()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DebugLog.d(tag, "Failed to read Provided error body: ${e.message}")
                    ""
                }
            }
        return parseErrorInfo(
            status = response.code,
            body = text,
            tag = tag,
            retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
            rateLimitSource = response.header("X-Enclave-Rate-Limit-Source"),
        )
    }

    /** Parses `{error:{code,message}}` from an already-read error [body]. */
    fun parseErrorInfo(
        status: Int,
        body: String,
        tag: String,
        retryAfterMs: Long? = null,
        rateLimitSource: String? = null,
    ): ProvidedHttpErrorInfo {
        if (body.isBlank()) return ProvidedHttpErrorInfo(status, "", "", retryAfterMs, rateLimitSource)
        val root = parseObject(body, tag)
        val error = root?.get("error") as? JsonObject
        return ProvidedHttpErrorInfo(
            status = status,
            code = (error?.get("code") as? JsonPrimitive)?.contentOrNull.orEmpty(),
            message = (error?.get("message") as? JsonPrimitive)?.contentOrNull.orEmpty(),
            retryAfterMs = retryAfterMs,
            rateLimitSource = rateLimitSource,
        )
    }

    fun parseObject(
        body: String,
        tag: String,
    ): JsonObject? =
        try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.d(tag, "Failed to parse Provided body: ${e.message}")
            null
        }
}
