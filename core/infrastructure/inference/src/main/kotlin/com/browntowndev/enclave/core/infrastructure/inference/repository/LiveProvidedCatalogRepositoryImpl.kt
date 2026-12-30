package com.browntowndev.enclave.core.infrastructure.inference.repository

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.application.port.inference.PROVIDED_LIVE_CATALOG_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpErrorKind
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.support.debuglog.DebugLog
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
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Live merged Provided catalog through the Enclave proxy (ENC-1043,
 * ENC-1081, ENC-1082).
 *
 * POSTs `{}` (or `{"refresh":true}` on explicit user refresh) to
 * `providedLiveCatalog` with the signed-in user's Firebase ID token.
 * Parses `{models, builtAt}` including per-model provider `endpoints`.
 */
@Singleton
class LiveProvidedCatalogRepositoryImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointsPort: ProvidedEndpointsPort,
        private val okHttpClient: OkHttpClient,
    ) : LiveProvidedCatalogPort {
        private val stateFlow = MutableStateFlow<ProvidedCatalogLoadState>(ProvidedCatalogLoadState.Loading)
        override val state: StateFlow<ProvidedCatalogLoadState> = stateFlow.asStateFlow()

        private val catalogFlow = MutableStateFlow<List<ProvidedRosterModel>>(emptyList())
        override val catalog: StateFlow<List<ProvidedRosterModel>> = catalogFlow.asStateFlow()

        private val inFlightLock = Any()
        private var inFlight: CompletableDeferred<Boolean>? = null
        private var inFlightIsForced: Boolean = false
        private var lastSuccessfulFetchMillis: Long? = null
        private var generation: Long = 0

        @VisibleForTesting
        internal var clockMillis: () -> Long = { System.currentTimeMillis() }

        @VisibleForTesting
        internal var minRefreshIntervalMillis: Long = MIN_REFRESH_INTERVAL_MILLIS

        private data class RefreshClaim(
            val deferred: CompletableDeferred<Boolean>,
            val owner: Boolean,
            val generation: Long,
            val needsForcedFollowUp: Boolean = false,
        )

        /** Outcome of awaiting a coalesced fetch: retry as owner, or the fetch result. */
        private data class AwaitOutcome(
            val retryAsOwner: Boolean,
            val succeeded: Boolean,
        )

        override suspend fun refresh(forceRefresh: Boolean): Boolean {
            var retried = false
            while (true) {
                // Cooldown skip: no fetch ran, so success is just Loaded-ness
                // (ENC-1075 R2-7).
                val claim = claimRefreshSlot(forceRefresh) ?: return stateFlow.value is ProvidedCatalogLoadState.Loaded
                if (claim.owner) {
                    return runOwnedFetch(claim, forceRefresh)
                }
                val awaited = awaitClaimedFetch(claim)
                val retryLoop =
                    when {
                        claim.needsForcedFollowUp -> {
                            retried = false
                            true
                        }
                        awaited.retryAsOwner && retried -> return stateFlow.value is ProvidedCatalogLoadState.Loaded
                        awaited.retryAsOwner -> {
                            retried = true
                            true
                        }
                        // Coalesced callers share the in-flight fetch's outcome.
                        else -> return awaited.succeeded
                    }
                if (retryLoop) continue
            }
        }

        private suspend fun awaitClaimedFetch(claim: RefreshClaim): AwaitOutcome =
            try {
                AwaitOutcome(retryAsOwner = false, succeeded = claim.deferred.await())
            } catch (error: CancellationException) {
                if (currentCoroutineContext().isActive) AwaitOutcome(retryAsOwner = true, succeeded = false) else throw error
            }

        private fun claimRefreshSlot(forceRefresh: Boolean): RefreshClaim? =
            synchronized(inFlightLock) {
                val existing = inFlight
                when {
                    existing != null ->
                        RefreshClaim(
                            deferred = existing,
                            owner = false,
                            generation = generation,
                            needsForcedFollowUp = forceRefresh && !inFlightIsForced,
                        )
                    !forceRefresh && isInCooldownLocked() -> null
                    else -> {
                        if (stateFlow.value !is ProvidedCatalogLoadState.Loaded) {
                            stateFlow.value = ProvidedCatalogLoadState.Loading
                        }
                        inFlightIsForced = forceRefresh
                        CompletableDeferred<Boolean>()
                            .also { inFlight = it }
                            .let { RefreshClaim(it, owner = true, generation = generation) }
                    }
                }
            }

        private suspend fun runOwnedFetch(
            claim: RefreshClaim,
            forceRefresh: Boolean,
        ): Boolean {
            var cancellation: CancellationException? = null
            var succeeded = false
            try {
                succeeded = fetchCatalog(claim.generation, forceRefresh)
            } catch (error: CancellationException) {
                cancellation = error
                throw error
            } catch (error: Throwable) {
                try {
                    DebugLog.w(TAG, "live catalog fetch failed (${error::class.simpleName})")
                } catch (logCancel: CancellationException) {
                    throw logCancel
                } catch (_: Throwable) {
                    // Logging must never prevent reporting the fetch failure.
                }
                recordFailureIfUnloaded(
                    capturedGeneration = claim.generation,
                    failure = ProvidedCatalogLoadState.Failed(ProvidedCatalogFailureReason.TRANSPORT_FAILURE),
                )
            } finally {
                synchronized(inFlightLock) {
                    if (inFlight === claim.deferred) {
                        inFlight = null
                        inFlightIsForced = false
                    }
                }
                if (cancellation != null) {
                    claim.deferred.completeExceptionally(cancellation)
                } else {
                    claim.deferred.complete(succeeded)
                }
            }
            return succeeded
        }

        override suspend fun clear() {
            val detached =
                synchronized(inFlightLock) {
                    generation += 1
                    lastSuccessfulFetchMillis = null
                    inFlightIsForced = false
                    catalogFlow.value = emptyList()
                    stateFlow.value = ProvidedCatalogLoadState.SignedOut
                    inFlight.also { inFlight = null }
                }
            detached?.complete(false)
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

        private suspend fun fetchCatalog(
            capturedGeneration: Long,
            forceRefresh: Boolean,
        ): Boolean {
            val request = buildAuthorizedRequest(capturedGeneration, forceRefresh) ?: return false
            val (status, text) = ProvidedHttpSupport.executeText(okHttpClient, request)
            if (status !in SUCCESS_RANGE) {
                handleHttpFailure(capturedGeneration, status, text)
                return false
            }
            val parsed = parseModels(text, TAG)
            if (parsed == null || parsed.models.isEmpty() || parsed.skippedRows > 0) {
                recordFailureIfUnloaded(
                    capturedGeneration,
                    ProvidedCatalogLoadState.Failed(ProvidedCatalogFailureReason.MALFORMED_PAYLOAD),
                )
                return false
            }
            return synchronized(inFlightLock) {
                if (generation == capturedGeneration) {
                    catalogFlow.value = parsed.models
                    stateFlow.value =
                        ProvidedCatalogLoadState.Loaded(
                            models = parsed.models,
                            builtAtMillis = parsed.builtAtMillis,
                            trendingModelIds = parsed.trendingModelIds,
                        )
                    lastSuccessfulFetchMillis = clockMillis()
                    true
                } else {
                    false
                }
            }
        }

        private suspend fun buildAuthorizedRequest(
            capturedGeneration: Long,
            forceRefresh: Boolean,
        ): Request? {
            val token = tokenPort.idToken()?.takeIf { it.isNotBlank() }
            if (token == null) {
                recordFailureIfUnloaded(capturedGeneration, ProvidedCatalogLoadState.SignedOut)
                return null
            }
            val endpoint = endpointsPort.url(PROVIDED_LIVE_CATALOG_FUNCTION)?.takeIf { it.isNotBlank() }
            if (endpoint == null) {
                recordFailureIfUnloaded(
                    capturedGeneration,
                    ProvidedCatalogLoadState.Failed(ProvidedCatalogFailureReason.ENDPOINT_UNCONFIGURED),
                )
                return null
            }
            val bodyJson = if (forceRefresh) REFRESH_BODY else EMPTY_BODY
            return Request
                .Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }

        private fun handleHttpFailure(
            capturedGeneration: Long,
            status: Int,
            text: String,
        ) {
            val info = ProvidedHttpSupport.parseErrorInfo(status, text, TAG)
            val reason =
                if (info.kind == ProvidedHttpErrorKind.UNAUTHENTICATED) {
                    ProvidedCatalogFailureReason.UNAUTHENTICATED
                } else {
                    ProvidedCatalogFailureReason.HTTP_ERROR
                }
            recordFailureIfUnloaded(
                capturedGeneration,
                ProvidedCatalogLoadState.Failed(reason = reason, httpStatus = status),
            )
        }

        private companion object {
            const val TAG = "LiveProvidedCatalog"
            const val EMPTY_BODY = "{}"
            const val REFRESH_BODY = """{"refresh":true}"""
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
            val SUCCESS_RANGE = 200..299
            const val MIN_REFRESH_INTERVAL_MILLIS = 60_000L
        }
    }

private data class ParsedCatalog(
    val models: List<ProvidedRosterModel>,
    val builtAtMillis: Long?,
    val trendingModelIds: List<String>,
    val totalRows: Int,
    val skippedRows: Int,
)

private fun parseModels(
    text: String,
    tag: String,
): ParsedCatalog? {
    val root = ProvidedHttpSupport.parseObject(text, tag) ?: return null
    val rows =
        try {
            root["models"]?.jsonArray
        } catch (_: Exception) {
            null
        } ?: return null
    val builtAtMillis = longOrNullStrict(root, "builtAt")?.takeIf { it > 0L }
    val trendingModelIds = parseTrendingModelIds(root["trendingModelIds"])
    var skipped = 0
    val models = mutableListOf<ProvidedRosterModel>()
    val seenIds = mutableSetOf<String>()
    rows.forEach { element ->
        val model = parseRow(element, seenIds)
        if (model == null) skipped++ else models += model
    }
    return ParsedCatalog(
        models = models,
        builtAtMillis = builtAtMillis,
        trendingModelIds = trendingModelIds,
        totalRows = rows.size,
        skippedRows = skipped,
    )
}

private fun parseTrendingModelIds(element: JsonElement?): List<String> {
    val array = element as? JsonArray ?: return emptyList()
    val seen = LinkedHashSet<String>()
    array.forEach { item ->
        val id =
            (item as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        if (id != null) {
            seen.add(id)
        }
    }
    return seen.toList()
}

private val WHITESPACE_REGEX = Regex("\\s+")

private fun parseRow(
    element: JsonElement,
    seenIds: MutableSet<String>,
): ProvidedRosterModel? {
    val row = element as? JsonObject ?: return null
    val id = stringOrNull(row, "id") ?: return null
    val namePrimitive = row["name"] as? JsonPrimitive
    if (namePrimitive != null && !namePrimitive.isString) return null
    if (!seenIds.add(id)) return null
    val displayName = namePrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: id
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
        contextLength = positiveIntOrNull(row, "contextWindowTokens") ?: 0,
        promptUsdPerMillion = priceOrZero(row, "promptUsdPerMillion"),
        completionUsdPerMillion = priceOrZero(row, "completionUsdPerMillion"),
        supportsReasoning = false,
        endpoints = endpoints,
        allProvidersDown = allProvidersDown,
        // ENC-1306: strict boolean read; absent or non-boolean reads
        // as false, so pre-flag cached blobs stay unflagged.
        requiresDataCollection =
            (row["requiresDataCollection"] as? JsonPrimitive)
                ?.takeIf { !it.isString }
                ?.booleanOrNull ?: false,
    )
}

private fun parseEndpoints(element: JsonElement?): List<OpenRouterModelEndpoint> {
    val array = element as? JsonArray ?: return emptyList()
    return array.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val providerName = stringOrNull(obj, "providerName") ?: return@mapNotNull null
        val slug =
            stringOrNull(obj, "tag")
                ?: providerName.lowercase(Locale.ROOT).replace(WHITESPACE_REGEX, "-")
        val status = intOrNullStrict(obj, "status")
        val pricingObj = obj["pricing"] as? JsonObject
        OpenRouterModelEndpoint(
            providerName = providerName,
            providerSlug = slug,
            contextLength = positiveIntOrNull(obj, "contextLength") ?: 0,
            promptPriceUsdPerMillion = pricingObj?.let { priceOrZero(it, "promptUsdPerMillion") } ?: 0.0,
            completionPriceUsdPerMillion = pricingObj?.let { priceOrZero(it, "completionUsdPerMillion") } ?: 0.0,
            quantization = stringOrNull(obj, "quantization").orEmpty(),
            isOperational = status == null || status >= 0,
            uptime1d = doubleOrNullStrict(obj, "uptimeLast1d")?.takeIf { it.isFinite() },
            latency30m = null,
            throughput30m = null,
            status = status,
            uptime30m = doubleOrNullStrict(obj, "uptimeLast30m")?.takeIf { it.isFinite() },
            maxCompletionTokens = positiveIntOrNull(obj, "maxCompletionTokens"),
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

private fun intOrNullStrict(
    obj: JsonObject,
    field: String,
): Int? = (obj[field] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

private fun longOrNullStrict(
    obj: JsonObject,
    field: String,
): Long? = (obj[field] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

private fun doubleOrNullStrict(
    obj: JsonObject,
    field: String,
): Double? = (obj[field] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

private fun positiveIntOrNull(
    obj: JsonObject,
    field: String,
): Int? {
    val value = doubleOrNullStrict(obj, field) ?: return null
    if (!value.isFinite() || value <= 0) return null
    return value.coerceAtMost(Int.MAX_VALUE.toDouble()).toInt()
}

private fun priceOrZero(
    row: JsonObject,
    field: String,
): Double {
    val value = doubleOrNullStrict(row, field) ?: return 0.0
    return if (value.isFinite() && value >= 0) value else 0.0
}
