package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.application.port.inference.PROVIDED_LIVE_CATALOG_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Live Provided catalog through the Enclave proxy (ENC-1043): POSTs an
 * empty JSON body to the `providedLiveCatalog` function with the
 * signed-in user's Firebase ID token. The server resolves the caller's
 * provisioned key, fetches and caches the live OpenRouter list for
 * five minutes, and returns `{models}`; the client never calls a
 * provider API and never holds a provider key.
 *
 * The token and endpoint come from the shared Provided ports
 * ([ProvidedInferenceTokenPort] / [ProvidedEndpointsPort]), the same
 * plumbing the inference proxy and BYOK discovery use. Request
 * execution goes through [ProvidedHttpSupport].
 *
 * [refresh] never throws (cancellation aside): signed-out, endpoint
 * missing, any non-200 status, malformed payloads, and transport
 * failures all keep the prior [catalog], so consumers fall back to
 * the Remote Config roster until the first successful fetch.
 * Concurrent refreshes share one in-flight call, and a minimum
 * interval between successful fetches ([MIN_REFRESH_INTERVAL_MILLIS])
 * stops collection-triggered refreshes from hammering the proxy.
 * Payload acceptance is all-or-nothing: one malformed row in a
 * non-empty `models` array rejects the whole payload and keeps the
 * prior catalog. Row mapping follows the endpoint shape: `id` is
 * required, a missing or blank `name` falls back to the id,
 * `isMultimodal` defaults false, `contextWindowTokens` defaults 0
 * (clamped to `[0, Int.MAX_VALUE]`), and both pricing fields default
 * 0.0. The endpoint sends no reasoning flag today, so
 * `supportsReasoning` is always false here; the roster merge enriches
 * it from Remote Config (ENC-1043).
 */
@Singleton
class LiveProvidedCatalogRepositoryImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointsPort: ProvidedEndpointsPort,
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
    ) : LiveProvidedCatalogPort {
        private val catalogFlow = MutableStateFlow<List<ProvidedRosterModel>>(emptyList())
        override val catalog: StateFlow<List<ProvidedRosterModel>> = catalogFlow.asStateFlow()

        private val inFlightLock = Any()
        private var inFlight: CompletableDeferred<Unit>? = null
        private var lastSuccessfulFetchMillis: Long? = null

        /** Test seam: clock for the cooldown check. Production uses wall time. */
        internal var clockMillis: () -> Long = { System.currentTimeMillis() }

        /** Test seam: minimum interval between successful fetches. */
        internal var minRefreshIntervalMillis: Long = MIN_REFRESH_INTERVAL_MILLIS

        override suspend fun refresh() {
            val claim =
                synchronized(inFlightLock) {
                    val existing = inFlight
                    when {
                        existing != null -> existing to false
                        isInCooldownLocked() -> null
                        else -> CompletableDeferred<Unit>().also { inFlight = it } to true
                    }
                } ?: return
            val (deferred, owner) = claim
            if (!owner) {
                deferred.await()
                return
            }
            var cancellation: CancellationException? = null
            try {
                fetchCatalog()
            } catch (error: CancellationException) {
                cancellation = error
                throw error
            } catch (error: Throwable) {
                logCautionally(
                    "Live Provided catalog refresh failed; keeping prior catalog: ${error.message}",
                )
            } finally {
                // Clear inFlight BEFORE completing the deferred so a
                // refresh arriving in the completion window starts a
                // new fetch instead of joining the completed one.
                // Completion lives in finally so waiters are released
                // even if fetch or logging threw a non-Exception
                // Throwable. Owner cancellation completes
                // exceptionally so waiters are released with it,
                // never left suspended.
                synchronized(inFlightLock) {
                    if (inFlight === deferred) {
                        inFlight = null
                    }
                }
                if (cancellation != null) {
                    deferred.completeExceptionally(cancellation)
                } else {
                    deferred.complete(Unit)
                }
            }
            cancellation?.let { throw it }
        }

        override suspend fun clear() {
            synchronized(inFlightLock) {
                lastSuccessfulFetchMillis = null
            }
            catalogFlow.value = emptyList()
        }

        private fun isInCooldownLocked(): Boolean {
            val last = lastSuccessfulFetchMillis ?: return false
            if (minRefreshIntervalMillis <= 0) return false
            return clockMillis() - last < minRefreshIntervalMillis
        }

        private fun logCautionally(message: String) {
            try {
                loggingPort.warning(TAG, message)
            } catch (_: Throwable) {
                // Logging failure must never break refresh completion.
            }
        }

        private suspend fun fetchCatalog() {
            val token = tokenPort.idToken()?.takeIf { it.isNotBlank() } ?: return
            val endpoint =
                endpointsPort.url(PROVIDED_LIVE_CATALOG_FUNCTION)?.takeIf { it.isNotBlank() } ?: return
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .post(EMPTY_BODY.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            val (status, text) = ProvidedHttpSupport.executeText(okHttpClient, request)
            if (status !in SUCCESS_RANGE) {
                val info = ProvidedHttpSupport.parseErrorInfo(status, text, loggingPort, TAG)
                logCautionally(
                    "Live Provided catalog HTTP $status code=${info.code.ifBlank { "http_$status" }}; " +
                        "keeping prior catalog",
                )
                return
            }
            val parsed = parseModels(text)
            if (parsed == null || parsed.models.isEmpty() || parsed.skippedRows > 0) {
                logCautionally(
                    "Live Provided catalog payload rejected (rows=${parsed?.totalRows ?: 0}, " +
                        "skipped=${parsed?.skippedRows ?: 0}); keeping prior catalog",
                )
                return
            }
            catalogFlow.value = parsed.models
            synchronized(inFlightLock) {
                lastSuccessfulFetchMillis = clockMillis()
            }
        }

        private data class ParsedCatalog(
            val models: List<ProvidedRosterModel>,
            val totalRows: Int,
            val skippedRows: Int,
        )

        private fun parseModels(text: String): ParsedCatalog? {
            val root = ProvidedHttpSupport.parseObject(text, loggingPort, TAG) ?: return null
            val rows =
                try {
                    root["models"]?.jsonArray
                } catch (_: Exception) {
                    null
                } ?: return null
            var skipped = 0
            val models = mutableListOf<ProvidedRosterModel>()
            val seenIds = mutableSetOf<String>()
            rows.forEach { element ->
                val model = parseRow(element, seenIds)
                if (model == null) {
                    skipped++
                } else {
                    models += model
                }
            }
            return ParsedCatalog(models = models, totalRows = rows.size, skippedRows = skipped)
        }

        /** Maps one row, or returns null when the row is malformed or a duplicate id. */
        private fun parseRow(
            element: JsonElement,
            seenIds: MutableSet<String>,
        ): ProvidedRosterModel? {
            val row = element as? JsonObject ?: return null
            val idPrimitive = row["id"] as? JsonPrimitive
            val id =
                if (idPrimitive != null && idPrimitive.isString) {
                    idPrimitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                } ?: return null
            val namePrimitive = row["name"] as? JsonPrimitive
            if (namePrimitive != null && !namePrimitive.isString) {
                return null
            }
            if (!seenIds.add(id)) {
                return null
            }
            val displayName =
                namePrimitive
                    ?.contentOrNull
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() } ?: id
            return ProvidedRosterModel(
                modelId = id,
                displayName = displayName,
                isMultimodal = (row["isMultimodal"] as? JsonPrimitive)?.booleanOrNull ?: false,
                contextLength = contextWindowOrZero(row),
                promptUsdPerMillion = priceOrZero(row, "promptUsdPerMillion"),
                completionUsdPerMillion = priceOrZero(row, "completionUsdPerMillion"),
                // The endpoint sends no reasoning flag today (ENC-1043).
                supportsReasoning = false,
            )
        }

        private fun contextWindowOrZero(row: JsonObject): Int {
            val value = (row["contextWindowTokens"] as? JsonPrimitive)?.doubleOrNull ?: return 0
            if (!value.isFinite() || value <= 0) return 0
            if (value >= Int.MAX_VALUE.toDouble()) return Int.MAX_VALUE
            return value.toInt()
        }

        private fun priceOrZero(
            row: JsonObject,
            field: String,
        ): Double {
            val value = (row[field] as? JsonPrimitive)?.doubleOrNull ?: return 0.0
            return if (value.isFinite() && value >= 0) value else 0.0
        }

        private companion object {
            const val TAG = "LiveProvidedCatalog"
            const val EMPTY_BODY = "{}"
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
            val SUCCESS_RANGE = 200..299

            /** Minimum interval between successful live fetches (collect-triggered refresh guard). */
            const val MIN_REFRESH_INTERVAL_MILLIS = 60_000L
        }
    }
