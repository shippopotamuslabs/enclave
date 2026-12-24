package com.browntowndev.enclave.core.infrastructure.inference.repository

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.application.port.inference.PROVIDED_LIVE_CATALOG_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogFailureReason
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Live merged Provided catalog through the Enclave proxy (ENC-1043,
 * ENC-1081, ENC-1082).
 *
 * POSTs `{}` (or `{"refresh":true}` on explicit user refresh) to
 * `providedLiveCatalog` with the signed-in user's Firebase ID token.
 * Parses `{models, builtAt}` including per-model provider `endpoints`.
 *
 * Explicit state contract (ENC-1081):
 * - Starts in [ProvidedCatalogLoadState.Loading].
 * - Missing/blank ID token emits [ProvidedCatalogLoadState.SignedOut] when
 *   no prior successful load exists.
 * - Any failure before the first successful fetch emits
 *   [ProvidedCatalogLoadState.Failed] with a classified reason; failures
 *   after a successful fetch keep the prior [ProvidedCatalogLoadState.Loaded]
 *   session cache.
 * - [clear] transitions to [ProvidedCatalogLoadState.SignedOut] and bumps
 *   the generation counter so detached in-flight fetches never write back.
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
        private val stateFlow = MutableStateFlow<ProvidedCatalogLoadState>(ProvidedCatalogLoadState.Loading)
        override val state: StateFlow<ProvidedCatalogLoadState> = stateFlow.asStateFlow()

        private val catalogFlow = MutableStateFlow<List<ProvidedRosterModel>>(emptyList())
        override val catalog: StateFlow<List<ProvidedRosterModel>> = catalogFlow.asStateFlow()

        private val inFlightLock = Any()
        private var inFlight: CompletableDeferred<Unit>? = null
        private var lastSuccessfulFetchMillis: Long? = null
        private var generation: Long = 0

        @VisibleForTesting
        internal var clockMillis: () -> Long = { System.currentTimeMillis() }

        @VisibleForTesting
        internal var minRefreshIntervalMillis: Long = MIN_REFRESH_INTERVAL_MILLIS

        private data class RefreshClaim(
            val deferred: CompletableDeferred<Unit>,
            val owner: Boolean,
            val generation: Long,
        )

        override suspend fun refresh(forceRefresh: Boolean) {
            var retried = false
            while (true) {
                val claim = claimRefreshSlot(forceRefresh) ?: return
                if (claim.owner) {
                    runOwnedFetch(claim, forceRefresh)
                    return
                }
                val retryAsOwner = awaitClaimedFetch(claim)
                if (!retryAsOwner || retried) return
                retried = true
            }
        }

        private suspend fun awaitClaimedFetch(claim: RefreshClaim): Boolean =
            try {
                claim.deferred.await()
                false
            } catch (error: CancellationException) {
                if (currentCoroutineContext().isActive) true else throw error
            }

        private fun claimRefreshSlot(forceRefresh: Boolean): RefreshClaim? =
            synchronized(inFlightLock) {
                val existing = inFlight
                when {
                    existing != null -> RefreshClaim(existing, owner = false, generation = generation)
                    !forceRefresh && isInCooldownLocked() -> null
                    else ->
                        CompletableDeferred<Unit>()
                            .also { inFlight = it }
                            .let { RefreshClaim(it, owner = true, generation = generation) }
                }
            }

        private suspend fun runOwnedFetch(
            claim: RefreshClaim,
            forceRefresh: Boolean,
        ) {
            var cancellation: CancellationException? = null
            try {
                fetchCatalog(claim.generation, forceRefresh)
            } catch (error: CancellationException) {
                cancellation = error
                throw error
            } catch (error: Throwable) {
                logCautionally(
                    "Live Provided catalog transport failure: ${error::class.simpleName}: ${error.message}",
                )
                recordFailureIfUnloaded(
                    capturedGeneration = claim.generation,
                    failure = ProvidedCatalogLoadState.Failed(ProvidedCatalogFailureReason.TRANSPORT_FAILURE),
                )
            } finally {
                synchronized(inFlightLock) {
                    if (inFlight === claim.deferred) {
                        inFlight = null
                    }
                }
                if (cancellation != null) {
                    claim.deferred.completeExceptionally(cancellation)
                } else {
                    claim.deferred.complete(Unit)
                }
            }
        }

        override suspend fun clear() {
            val detached =
                synchronized(inFlightLock) {
                    generation += 1
                    lastSuccessfulFetchMillis = null
                    catalogFlow.value = emptyList()
                    stateFlow.value = ProvidedCatalogLoadState.SignedOut
                    inFlight.also { inFlight = null }
                }
            detached?.complete(Unit)
        }

        private fun isInCooldownLocked(): Boolean {
            val last = lastSuccessfulFetchMillis ?: return false
            if (minRefreshIntervalMillis <= 0) return false
            return clockMillis() - last < minRefreshIntervalMillis
        }

        private fun recordFailureIfUnloaded(
            capturedGeneration: Long,
            failure: ProvidedCatalogLoadState,
        ) {
            synchronized(inFlightLock) {
                if (generation == capturedGeneration && stateFlow.value !is ProvidedCatalogLoadState.Loaded) {
                    stateFlow.value = failure
                }
            }
        }

        private fun logCautionally(message: String) {
            try {
                loggingPort.warning(TAG, message)
            } catch (_: Throwable) {
                // Logging failure must never break refresh completion.
            }
        }

        private suspend fun fetchCatalog(
            capturedGeneration: Long,
            forceRefresh: Boolean,
        ) {
            val token = tokenPort.idToken()?.takeIf { it.isNotBlank() }
            if (token == null) {
                logCautionally("Live Provided catalog skipped: unauthenticated")
                recordFailureIfUnloaded(capturedGeneration, ProvidedCatalogLoadState.SignedOut)
                return
            }
            val endpoint = endpointsPort.url(PROVIDED_LIVE_CATALOG_FUNCTION)?.takeIf { it.isNotBlank() }
            if (endpoint == null) {
                logCautionally("Live Provided catalog skipped: endpoint unconfigured")
                recordFailureIfUnloaded(
                    capturedGeneration,
                    ProvidedCatalogLoadState.Failed(ProvidedCatalogFailureReason.ENDPOINT_UNCONFIGURED),
                )
                return
            }
            val bodyJson = if (forceRefresh) REFRESH_BODY else EMPTY_BODY
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            val (status, text) = ProvidedHttpSupport.executeText(okHttpClient, request)
            if (status !in SUCCESS_RANGE) {
                val info = ProvidedHttpSupport.parseErrorInfo(status, text, loggingPort, TAG)
                val reason =
                    if (status == HTTP_UNAUTHORIZED) {
                        ProvidedCatalogFailureReason.UNAUTHENTICATED
                    } else {
                        ProvidedCatalogFailureReason.HTTP_ERROR
                    }
                logCautionally(
                    "Live Provided catalog HTTP $status code=${info.code.ifBlank { "http_$status" }}",
                )
                recordFailureIfUnloaded(
                    capturedGeneration,
                    ProvidedCatalogLoadState.Failed(reason = reason, httpStatus = status),
                )
                return
            }
            val parsed = parseModels(text)
            if (parsed == null || parsed.models.isEmpty() || parsed.skippedRows > 0) {
                logCautionally(
                    "Live Provided catalog payload rejected (rows=${parsed?.totalRows ?: 0}, " +
                        "skipped=${parsed?.skippedRows ?: 0})",
                )
                recordFailureIfUnloaded(
                    capturedGeneration,
                    ProvidedCatalogLoadState.Failed(ProvidedCatalogFailureReason.MALFORMED_PAYLOAD),
                )
                return
            }
            synchronized(inFlightLock) {
                if (generation == capturedGeneration) {
                    catalogFlow.value = parsed.models
                    stateFlow.value =
                        ProvidedCatalogLoadState.Loaded(
                            models = parsed.models,
                            builtAtMillis = parsed.builtAtMillis,
                        )
                    lastSuccessfulFetchMillis = clockMillis()
                }
            }
        }

        private data class ParsedCatalog(
            val models: List<ProvidedRosterModel>,
            val builtAtMillis: Long?,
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
            val builtAtMillis =
                (root["builtAt"] as? JsonPrimitive)
                    ?.longOrNull
                    ?.takeIf { it > 0L }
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
            return ParsedCatalog(
                models = models,
                builtAtMillis = builtAtMillis,
                totalRows = rows.size,
                skippedRows = skipped,
            )
        }

        private companion object {
            const val TAG = "LiveProvidedCatalog"
            const val EMPTY_BODY = "{}"
            const val REFRESH_BODY = """{"refresh":true}"""
            const val HTTP_UNAUTHORIZED = 401
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
            val SUCCESS_RANGE = 200..299
            const val MIN_REFRESH_INTERVAL_MILLIS = 60_000L
        }
    }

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
    val endpoints = parseEndpoints(row["endpoints"])
    val allProvidersDown =
        endpoints.isNotEmpty() &&
            endpoints.all { endpoint ->
                val epStatus = endpoint.status
                epStatus != null && epStatus < 0
            }
    return ProvidedRosterModel(
        modelId = id,
        displayName = displayName,
        isMultimodal = (row["isMultimodal"] as? JsonPrimitive)?.booleanOrNull ?: false,
        contextLength = contextWindowOrZero(row),
        promptUsdPerMillion = priceOrZero(row, "promptUsdPerMillion"),
        completionUsdPerMillion = priceOrZero(row, "completionUsdPerMillion"),
        supportsReasoning = false,
        endpoints = endpoints,
        allProvidersDown = allProvidersDown,
    )
}

private fun parseEndpoints(element: JsonElement?): List<OpenRouterModelEndpoint> {
    val array = element as? JsonArray ?: return emptyList()
    return array.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val providerName = stringOrNull(obj, "providerName") ?: return@mapNotNull null
        val slug = stringOrNull(obj, "tag") ?: providerName.lowercase().replace(' ', '-')
        val status = (obj["status"] as? JsonPrimitive)?.intOrNull
        val pricingObj = obj["pricing"] as? JsonObject
        val context =
            (obj["contextLength"] as? JsonPrimitive)?.doubleOrNull
                ?.takeIf { it.isFinite() && it > 0 }
                ?.coerceAtMost(Int.MAX_VALUE.toDouble())
                ?.toInt() ?: 0
        val maxCompletion =
            (obj["maxCompletionTokens"] as? JsonPrimitive)?.doubleOrNull
                ?.takeIf { it.isFinite() && it > 0 }
                ?.coerceAtMost(Int.MAX_VALUE.toDouble())
                ?.toInt()
        OpenRouterModelEndpoint(
            providerName = providerName,
            providerSlug = slug,
            contextLength = context,
            promptPriceUsdPerMillion = pricingObj?.let { priceOrZero(it, "promptUsdPerMillion") } ?: 0.0,
            completionPriceUsdPerMillion = pricingObj?.let { priceOrZero(it, "completionUsdPerMillion") } ?: 0.0,
            quantization = stringOrNull(obj, "quantization").orEmpty(),
            isOperational = status != null && status >= 0,
            uptime1d = (obj["uptimeLast1d"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() },
            latency30m = null,
            throughput30m = null,
            status = status,
            uptime30m = (obj["uptimeLast30m"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() },
            maxCompletionTokens = maxCompletion,
            name = stringOrNull(obj, "name"),
        )
    }
}

private fun stringOrNull(
    obj: JsonObject,
    field: String,
): String? =
    (obj[field] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.contentOrNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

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
