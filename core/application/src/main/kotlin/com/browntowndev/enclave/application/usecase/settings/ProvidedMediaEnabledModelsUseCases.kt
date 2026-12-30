package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.SetProvidedMediaModelEnabledOutcome
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Observes changes to the persisted provided-media enabled-models state (ENC-1158). */
class ObserveProvidedMediaEnabledModelsUseCase
    @Inject
    constructor(
        private val providedMediaEnabledModelsPort: ProvidedMediaEnabledModelsPort,
    ) {
        operator fun invoke(): Flow<ProvidedMediaEnabledModelsState> =
            providedMediaEnabledModelsPort.observeState()
    }

/**
 * Enables or disables one provided media model (ENC-1158).
 *
 * Mirrors [SetModelEnabledUseCase] seeding: when unseeded, [baselineModelIds]
 * (the currently visible Fal catalog ids) forms the base set in the same
 * atomic write as the toggle. Catalog ids carry no default-slot assignment
 * here, so no assignment blocking applies.
 */
class SetProvidedMediaModelEnabledUseCase
    @Inject
    constructor(
        private val providedMediaEnabledModelsPort: ProvidedMediaEnabledModelsPort,
    ) {
        suspend operator fun invoke(
            modelId: String,
            enabled: Boolean,
            baselineModelIds: Set<String> = emptySet(),
        ): SetProvidedMediaModelEnabledOutcome {
            val normalized = modelId.trim()
            if (normalized.isEmpty()) {
                return SetProvidedMediaModelEnabledOutcome.InvalidModelId
            }
            val currentState = providedMediaEnabledModelsPort.getState()
            val unseededBaselineIds =
                if (currentState.isSeeded) {
                    emptySet()
                } else {
                    ProvidedMediaEnabledModelsPolicy.normalizeIds(baselineModelIds)
                }
            providedMediaEnabledModelsPort.setModelEnabled(
                modelId = normalized,
                enabled = enabled,
                unseededBaselineIds = unseededBaselineIds,
            )
            return SetProvidedMediaModelEnabledOutcome.Updated
        }
    }

/**
 * Loads the live provided-media catalog from Fal (ENC-1158).
 *
 * Fetches with a blank credential: the Enclave proxy uses the server-held
 * `FAL_API_KEY` for a blank credential (see `ApiModelCatalogRepositoryImpl`).
 * Failures surface as [ProvidedMediaCatalogLoadState.Failed] so the Media tab
 * can show a retryable error; [refresh] re-invokes the fetch. The initial
 * fetch runs lazily on the first [refresh] call (driven by the ViewModel on
 * first collection via the delegate retry path), never at construction.
 */
@Singleton
class ObserveProvidedMediaCatalogUseCase(
    private val apiModelCatalogPort: ApiModelCatalogPort,
    private val nowMs: () -> Long,
) {
    @Inject
    constructor(apiModelCatalogPort: ApiModelCatalogPort) : this(
        apiModelCatalogPort = apiModelCatalogPort,
        nowMs = System::currentTimeMillis,
    )

    private val state = MutableStateFlow<ProvidedMediaCatalogLoadState>(ProvidedMediaCatalogLoadState.Loading)
    private val refreshMutex = Mutex()
    private var rateLimitedUntilMs: Long = 0L
    private var lastLoadedModels: List<DiscoveredApiModel>? = null

    /** The current catalog load state. */
    val loadState: StateFlow<ProvidedMediaCatalogLoadState> = state.asStateFlow()

    /**
     * (Re)fetches the trending Fal catalog page (ENC-1328). Returns true on
     * success. Honors 429 backoff without retrying in a burst and preserves
     * the last successful cached page on rate-limit.
     */
    suspend fun refresh(): Boolean = refreshMutex.withLock { fetchCatalog() }

    /**
     * Fetches only when the catalog is not already loaded, so a new
     * observer of this shared singleton never discards a loaded
     * catalog by re-entering a screen. The check runs under the same
     * lock as the fetch, so a call made while a fetch is in flight
     * waits for it and reuses its result instead of refetching.
     */
    suspend fun refreshIfNotLoaded(): Boolean =
        refreshMutex.withLock {
            if (state.value is ProvidedMediaCatalogLoadState.Loaded) {
                true
            } else {
                fetchCatalog()
            }
        }

    /**
     * Explicit single-query server-side Fal search (ENC-1328). Never called
     * while typing; honors 429 backoff without retrying in a burst.
     */
    suspend fun search(
        query: String,
        category: String? = null,
        status: String = "active",
    ): Result<List<DiscoveredApiModel>> {
        if (isRateLimited()) {
            return Result.failure(
                ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                    message = "Model catalog is temporarily rate-limited. Please try again shortly.",
                    retryAfterMs = (rateLimitedUntilMs - nowMs()).coerceAtLeast(0L),
                ),
            )
        }
        return try {
            val result =
                apiModelCatalogPort.fetchFalCatalogPage(
                    credential = "",
                    category = category,
                    query = query.trim().takeIf { it.isNotBlank() },
                    status = status,
                )
            Result.success(result.models)
        } catch (error: CancellationException) {
            throw error
        } catch (error: ApiModelCatalogException) {
            if (error.errorCode == ApiModelCatalogErrorCode.RATE_LIMITED) {
                recordRateLimitBackoff(error.retryAfterMs)
            }
            Result.failure(error)
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    /** Lock-held fetch body; callers must hold [refreshMutex]. */
    private suspend fun fetchCatalog(): Boolean {
        if (isRateLimited()) {
            state.value = lastLoadedModels?.let { ProvidedMediaCatalogLoadState.Loaded(models = it) }
                ?: ProvidedMediaCatalogLoadState.Failed
            return lastLoadedModels != null
        }
        state.value = lastLoadedModels?.let { ProvidedMediaCatalogLoadState.Loaded(models = it) }
            ?: ProvidedMediaCatalogLoadState.Loading
        return try {
            val result =
                apiModelCatalogPort.fetchFalCatalogPage(
                    credential = "",
                    category = null,
                    query = null,
                    status = "active",
                )
            lastLoadedModels = result.models
            state.value = ProvidedMediaCatalogLoadState.Loaded(models = result.models)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: ApiModelCatalogException) {
            if (error.errorCode == ApiModelCatalogErrorCode.RATE_LIMITED) {
                recordRateLimitBackoff(error.retryAfterMs)
                state.value = lastLoadedModels?.let { ProvidedMediaCatalogLoadState.Loaded(models = it) }
                    ?: ProvidedMediaCatalogLoadState.Failed
            } else {
                state.value = ProvidedMediaCatalogLoadState.Failed
            }
            false
        } catch (_: Throwable) {
            state.value = ProvidedMediaCatalogLoadState.Failed
            false
        }
    }

    private fun isRateLimited(): Boolean = nowMs() < rateLimitedUntilMs

    private fun recordRateLimitBackoff(retryAfterMs: Long?) {
        val delayMs = (retryAfterMs ?: DEFAULT_RATE_LIMIT_BACKOFF_MS).coerceAtLeast(MIN_RATE_LIMIT_BACKOFF_MS)
        rateLimitedUntilMs = nowMs() + delayMs
    }

    /** The currently visible catalog model ids, empty unless loaded. */
    fun currentModelIds(): Set<String> =
        (state.value as? ProvidedMediaCatalogLoadState.Loaded)
            ?.models
            ?.mapTo(HashSet()) { it.id }
            .orEmpty()

    private companion object {
        const val DEFAULT_RATE_LIMIT_BACKOFF_MS = 30_000L
        const val MIN_RATE_LIMIT_BACKOFF_MS = 1_000L
    }
}
