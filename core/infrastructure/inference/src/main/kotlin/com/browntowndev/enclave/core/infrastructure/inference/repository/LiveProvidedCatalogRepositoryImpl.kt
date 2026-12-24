package com.browntowndev.enclave.core.infrastructure.inference.repository

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.application.port.inference.PROVIDED_LIVE_CATALOG_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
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
 * Concurrent refreshes share one in-flight call; [clear] bumps a
 * generation counter and detaches the in-flight slot, so a fetch
 * that started before the clear never writes afterwards and
 * post-clear refreshes claim a fresh fetch. A minimum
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

        // Bumped by clear() so a fetch that started before the clear
        // cannot write its catalog or cooldown stamp afterwards.
        private var generation: Long = 0

        /** Test seam: clock for the cooldown check. Production uses wall time. */
        @VisibleForTesting
        internal var clockMillis: () -> Long = { System.currentTimeMillis() }

        /** Test seam: minimum interval between successful fetches. */
        @VisibleForTesting
        internal var minRefreshIntervalMillis: Long = MIN_REFRESH_INTERVAL_MILLIS

        private data class RefreshClaim(
            val deferred: CompletableDeferred<Unit>,
            val owner: Boolean,
            val generation: Long,
        )

        override suspend fun refresh() {
            // A waiter whose owner was cancelled retries once as the
            // new owner when its own job is still active; the retry
            // flag bounds this to one re-claim per cancellation cycle.
            var retried = false
            while (true) {
                val claim = claimRefreshSlot() ?: return
                if (claim.owner) {
                    runOwnedFetch(claim)
                    return
                }
                val retryAsOwner = awaitClaimedFetch(claim)
                if (!retryAsOwner || retried) return
                retried = true
            }
        }

        /**
         * Awaits a claimed in-flight fetch as a waiter. Returns true
         * when the owner was cancelled but this coroutine is still
         * active (the caller may re-claim once as the new owner);
         * rethrows when this coroutine itself was cancelled.
         */
        private suspend fun awaitClaimedFetch(claim: RefreshClaim): Boolean =
            try {
                claim.deferred.await()
                false
            } catch (error: CancellationException) {
                if (currentCoroutineContext().isActive) {
                    true
                } else {
                    throw error
                }
            }

        private fun claimRefreshSlot(): RefreshClaim? =
            synchronized(inFlightLock) {
                val existing = inFlight
                when {
                    existing != null -> RefreshClaim(existing, owner = false, generation = generation)
                    isInCooldownLocked() -> null
                    else ->
                        CompletableDeferred<Unit>()
                            .also { inFlight = it }
                            .let { RefreshClaim(it, owner = true, generation = generation) }
                }
            }

        private suspend fun runOwnedFetch(claim: RefreshClaim) {
            var cancellation: CancellationException? = null
            try {
                fetchCatalog(claim.generation)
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
                // exceptionally so waiters can retry as the new
                // owner, never left suspended. A detached deferred
                // (clear() already completed it) ignores both calls.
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
                    // The catalog write stays inside the same lock
                    // (ENC-1043 R3): a post-clear owner's
                    // generation-matched write can only claim after
                    // this section, so this clear cannot overwrite
                    // that write while its cooldown stamp survives.
                    catalogFlow.value = emptyList()
                    inFlight.also { inFlight = null }
                }
            // Release waiters on the pre-clear fetch without letting
            // the detached owner write afterwards: its captured
            // generation no longer matches, and post-clear refreshes
            // claim a fresh fetch instead of joining the stale slot.
            detached?.complete(Unit)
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

        private suspend fun fetchCatalog(capturedGeneration: Long) {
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
            // Write the catalog and stamp the cooldown together, and
            // only when clear() has not detached this fetch: a stale
            // generation leaves the cleared (empty) catalog and the
            // reset cooldown untouched.
            synchronized(inFlightLock) {
                if (generation == capturedGeneration) {
                    catalogFlow.value = parsed.models
                    lastSuccessfulFetchMillis = clockMillis()
                }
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


        private companion object {
            const val TAG = "LiveProvidedCatalog"
            const val EMPTY_BODY = "{}"
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
            val SUCCESS_RANGE = 200..299

            /** Minimum interval between successful live fetches (collect-triggered refresh guard). */
            const val MIN_REFRESH_INTERVAL_MILLIS = 60_000L
        }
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
