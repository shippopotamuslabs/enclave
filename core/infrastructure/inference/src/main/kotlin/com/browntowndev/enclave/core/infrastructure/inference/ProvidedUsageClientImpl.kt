package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.PROVIDED_USAGE_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedMonthlyUsagePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import kotlinx.coroutines.CancellationException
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
 * sends no uid and no body. Request execution and HTTP-error parsing
 * are shared with the inference client via [ProvidedHttpSupport];
 * [monthlyUsage] never throws (cancellation aside) — every failure,
 * including token/endpoint/request construction, maps into the
 * sealed result.
 */
@Singleton
class ProvidedUsageClientImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointPort: ProvidedEndpointsPort,
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
    ) : ProvidedMonthlyUsagePort {
        override suspend fun monthlyUsage(): ProvidedMonthlyUsageResult =
            try {
                fetchMonthlyUsage()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                loggingPort.warning(TAG, "Provided usage request failed: ${e.message}")
                ProvidedMonthlyUsageResult.Unavailable(CODE_NETWORK)
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Provided usage request failed: ${e.message}")
                ProvidedMonthlyUsageResult.Unavailable(CODE_UNAVAILABLE)
            }

        private suspend fun fetchMonthlyUsage(): ProvidedMonthlyUsageResult {
            val idToken = tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: return ProvidedMonthlyUsageResult.SignedOut
            val endpoint = endpointPort.url(PROVIDED_USAGE_FUNCTION)?.takeIf { it.isNotBlank() }
                ?: return ProvidedMonthlyUsageResult.Unavailable(CODE_NOT_CONFIGURED)
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $idToken")
                    .header("Accept", "application/json")
                    .get()
                    .build()
            val (status, body) = ProvidedHttpSupport.executeText(okHttpClient, request)
            if (status == HTTP_OK) {
                return parseSuccess(body)
                    ?: ProvidedMonthlyUsageResult.Unavailable(CODE_MALFORMED)
            }
            return mapHttpError(status, body)
        }

        private fun parseSuccess(body: String): ProvidedMonthlyUsageResult.Success? {
            val root = ProvidedHttpSupport.parseObject(body, loggingPort, TAG) ?: return null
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
            val info = ProvidedHttpSupport.parseErrorInfo(status, body, loggingPort, TAG)
            loggingPort.warning(TAG, "Provided usage HTTP $status code=${info.code}")
            return when (info.kind) {
                ProvidedHttpErrorKind.UNAUTHENTICATED ->
                    ProvidedMonthlyUsageResult.Unauthenticated

                ProvidedHttpErrorKind.ENTITLEMENT_REQUIRED ->
                    ProvidedMonthlyUsageResult.EntitlementRequired(info.code.ifBlank { "entitlement_required" })

                ProvidedHttpErrorKind.RATE_LIMITED ->
                    ProvidedMonthlyUsageResult.RateLimited

                // No dedicated allowance/key-provisioning variant: stays the
                // generic Unavailable carrying the server code.
                ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED,
                ProvidedHttpErrorKind.KEY_NOT_PROVISIONED,
                ProvidedHttpErrorKind.UPSTREAM,
                ->
                    ProvidedMonthlyUsageResult.Unavailable(info.code.ifBlank { "upstream_error" })
            }
        }

        private companion object {
            const val TAG = "ProvidedUsage"
            const val HTTP_OK = 200
            const val CODE_NOT_CONFIGURED = "not_configured"
            const val CODE_NETWORK = "network_error"
            const val CODE_MALFORMED = "malformed_response"
            const val CODE_UNAVAILABLE = "unavailable"
        }
    }
