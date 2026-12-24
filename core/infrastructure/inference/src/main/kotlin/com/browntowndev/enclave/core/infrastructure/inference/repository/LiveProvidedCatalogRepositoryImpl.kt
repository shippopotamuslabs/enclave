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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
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
 * missing, any non-200 status, and malformed payloads all keep the
 * prior [catalog], so consumers fall back to the Remote Config roster
 * until the first successful fetch. Concurrent refreshes share one
 * in-flight call. Row mapping follows the endpoint shape: `id` and
 * `name` are required (a missing name falls back to the id),
 * `isMultimodal` defaults false, `contextWindowTokens` defaults 0,
 * and both pricing fields default 0.0. The endpoint sends no
 * reasoning flag today, so `supportsReasoning` is always false here.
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

        override suspend fun refresh() {
            val (deferred, owner) =
                synchronized(inFlightLock) {
                    inFlight?.let { it to false }
                        ?: CompletableDeferred<Unit>().also { inFlight = it } to true
                }
            if (!owner) {
                deferred.await()
                return
            }
            try {
                fetchCatalog()
                deferred.complete(Unit)
            } catch (error: CancellationException) {
                // Release waiters normally: they observe the unchanged
                // catalog, not a cancellation they did not ask for.
                deferred.complete(Unit)
                throw error
            } catch (error: Exception) {
                loggingPort.warning(TAG, "Live Provided catalog refresh failed; keeping prior catalog", error)
                deferred.complete(Unit)
            } finally {
                synchronized(inFlightLock) {
                    if (inFlight === deferred) {
                        inFlight = null
                    }
                }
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
                loggingPort.warning(
                    TAG,
                    "Live Provided catalog HTTP $status code=${info.code.ifBlank { "http_$status" }}; " +
                        "keeping prior catalog",
                )
                return
            }
            val models = parseModels(text)
            if (models.isEmpty()) {
                loggingPort.warning(TAG, "Live Provided catalog payload malformed; keeping prior catalog")
                return
            }
            catalogFlow.value = models
        }

        private fun parseModels(text: String): List<ProvidedRosterModel> {
            val root =
                try {
                    Json.parseToJsonElement(text).jsonObject
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    return emptyList()
                }
            val rows =
                try {
                    root["models"]?.jsonArray
                } catch (_: Exception) {
                    null
                } ?: return emptyList()
            val models =
                rows.mapNotNull { element ->
                    val row = element as? JsonObject ?: return@mapNotNull null
                    val id =
                        row.stringField("id")?.trim()?.takeIf { it.isNotEmpty() }
                            ?: return@mapNotNull null
                    ProvidedRosterModel(
                        modelId = id,
                        displayName = row.stringField("name")?.trim()?.takeIf { it.isNotEmpty() } ?: id,
                        isMultimodal = (row["isMultimodal"] as? JsonPrimitive)?.booleanOrNull ?: false,
                        contextLength =
                            ((row["contextWindowTokens"] as? JsonPrimitive)?.intOrNull ?: 0)
                                .coerceAtLeast(0),
                        promptUsdPerMillion = priceOrZero(row, "promptUsdPerMillion"),
                        completionUsdPerMillion = priceOrZero(row, "completionUsdPerMillion"),
                        // The endpoint sends no reasoning flag today (ENC-1043).
                        supportsReasoning = false,
                    )
                }
            return models.distinctBy(ProvidedRosterModel::modelId)
        }

        private fun JsonObject.stringField(name: String): String? =
            (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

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
        }
    }
