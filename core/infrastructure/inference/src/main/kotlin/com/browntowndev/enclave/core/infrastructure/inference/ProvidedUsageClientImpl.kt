package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedMonthlyUsagePort
import com.browntowndev.enclave.application.port.inference.ProvidedUsageEndpointPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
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
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * HTTP client for the user-authed `providedUsage` function (ENC-1155).
 * Mirrors [ProvidedInferenceServiceImpl]'s token/endpoint/error
 * discipline, but this is a read: failures return typed
 * [ProvidedMonthlyUsageResult] variants instead of throwing, and a
 * missing token maps to `SignedOut` (never an invented request).
 * The uid is taken only from the ID token server-side; the client
 * sends no uid and no body.
 */
@Singleton
class ProvidedUsageClientImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointPort: ProvidedUsageEndpointPort,
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
    ) : ProvidedMonthlyUsagePort {
        override suspend fun monthlyUsage(): ProvidedMonthlyUsageResult {
            val idToken = tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: return ProvidedMonthlyUsageResult.SignedOut
            val endpoint = endpointPort.endpointUrl()?.takeIf { it.isNotBlank() }
                ?: return ProvidedMonthlyUsageResult.Unavailable(CODE_NOT_CONFIGURED)
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $idToken")
                    .header("Accept", "application/json")
                    .get()
                    .build()
            val call = okHttpClient.newCall(request)
            val text =
                try {
                    withContext(Dispatchers.IO) {
                        suspendCancellableCoroutine<Pair<Int, String>> { cont ->
                            cont.invokeOnCancellation { call.cancel() }
                            try {
                                if (cont.isActive) {
                                    val result =
                                        call.execute().use { response ->
                                            response.code to response.body?.string().orEmpty()
                                        }
                                    cont.resume(result) {}
                                }
                            } catch (e: Throwable) {
                                if (cont.isActive) cont.resumeWithException(e)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    loggingPort.warning(TAG, "Provided usage request failed: ${e.message}")
                    return ProvidedMonthlyUsageResult.Unavailable(CODE_NETWORK)
                }
            val (status, body) = text
            if (status == HTTP_OK) {
                return parseSuccess(body)
                    ?: ProvidedMonthlyUsageResult.Unavailable(CODE_MALFORMED)
            }
            return mapHttpError(status, body)
        }

        private fun parseSuccess(body: String): ProvidedMonthlyUsageResult.Success? {
            val root = parseObject(body) ?: return null
            if ((root["ok"] as? JsonPrimitive)?.contentOrNull != "true") return null
            val strings = stringFields(root, "periodKey", "planKey") ?: return null
            val longs =
                longFields(
                    root,
                    "allowanceMicroUsd",
                    "settledTokensMicroUsd",
                    "settledComputeMicroUsd",
                    "reservedTokensMicroUsd",
                    "reservedComputeMicroUsd",
                    "periodEndMillis",
                ) ?: return null
            return ProvidedMonthlyUsageResult.Success(
                ProvidedMonthlyUsage(
                    periodKey = strings[0],
                    planKey = strings[1],
                    allowanceMicroUsd = longs[0],
                    settledTokensMicroUsd = longs[1],
                    settledComputeMicroUsd = longs[2],
                    reservedTokensMicroUsd = longs[3],
                    reservedComputeMicroUsd = longs[4],
                    periodEndMillis = longs[5],
                ),
            )
        }

        private fun stringFields(
            root: JsonObject,
            vararg names: String,
        ): List<String>? =
            names
                .map { (root[it] as? JsonPrimitive)?.contentOrNull?.takeIf { value -> value.isNotBlank() } }
                .takeIf { values -> values.none { it == null } }
                ?.filterNotNull()

        private fun longFields(
            root: JsonObject,
            vararg names: String,
        ): List<Long>? =
            names
                .map { (root[it] as? JsonPrimitive)?.longOrNull }
                .takeIf { values -> values.none { it == null } }
                ?.filterNotNull()

        private fun mapHttpError(
            status: Int,
            body: String,
        ): ProvidedMonthlyUsageResult {
            val root = parseObject(body)
            val error = root?.get("error") as? JsonObject
            val code = (error?.get("code") as? JsonPrimitive)?.contentOrNull.orEmpty()
            loggingPort.warning(TAG, "Provided usage HTTP $status code=$code")
            return when {
                status == HTTP_UNAUTHORIZED || code == "unauthenticated" ->
                    ProvidedMonthlyUsageResult.Unauthenticated

                status == HTTP_FORBIDDEN || code == "entitlement_required" ->
                    ProvidedMonthlyUsageResult.EntitlementRequired(code.ifBlank { "entitlement_required" })

                status == HTTP_TOO_MANY_REQUESTS || code == "rate_limited" ->
                    ProvidedMonthlyUsageResult.RateLimited

                else ->
                    ProvidedMonthlyUsageResult.Unavailable(code.ifBlank { "upstream_error" })
            }
        }

        private fun parseObject(body: String): JsonObject? =
            try {
                Json.parseToJsonElement(body) as? JsonObject
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.debug(TAG, "Failed to parse Provided usage body: ${e.message}")
                null
            }

        private companion object {
            const val TAG = "ProvidedUsage"
            const val HTTP_OK = 200
            const val HTTP_UNAUTHORIZED = 401
            const val HTTP_FORBIDDEN = 403
            const val HTTP_TOO_MANY_REQUESTS = 429
            const val CODE_NOT_CONFIGURED = "not_configured"
            const val CODE_NETWORK = "network_error"
            const val CODE_MALFORMED = "malformed_response"
        }
    }
