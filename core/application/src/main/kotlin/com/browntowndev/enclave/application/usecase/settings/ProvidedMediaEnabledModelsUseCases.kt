package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff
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
            if (!currentState.isSeeded && baselineModelIds.isEmpty()) {
                providedMediaEnabledModelsPort.setModelDisabledOverride(
                    modelId = normalized,
                    disabled = !enabled,
                )
                return SetProvidedMediaModelEnabledOutcome.Updated
            }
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
class ObserveProvidedMediaCatalogUseCase
    @Inject
    constructor(
        private val apiModelCatalogPort: ApiModelCatalogPort,
        private val backoff: FalCatalogRateLimitBackoff,
    ) {
        private val state = MutableStateFlow<ProvidedMediaCatalogLoadState>(ProvidedMediaCatalogLoadState.Loading)
        private val refreshMutex = Mutex()

        /** The current catalog load state. */
        val loadState: StateFlow<ProvidedMediaCatalogLoadState> = state.asStateFlow()

        /** Fetches the trending Fal catalog page. Returns true only on a fresh success. */
        suspend fun refresh(): Boolean = refreshMutex.withLock { fetchCatalog() }

        /**
         * Fetches only when the catalog is not already loaded, reusing an
         * in-flight fetch if one is already running.
         */
        suspend fun refreshIfNotLoaded(): Boolean =
            refreshMutex.withLock {
                if (state.value is ProvidedMediaCatalogLoadState.Loaded) {
                    true
                } else {
                    fetchCatalog()
                }
            }

        /** Runs one server-side Fal search query without automatic retries during backoff. */
        suspend fun search(
            query: String,
            category: String? = null,
            status: String = "active",
        ): Result<List<DiscoveredApiModel>> {
            if (backoff.isRateLimited()) {
                return Result.failure(
                    ApiModelCatalogException(
                        errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                        message = "Model catalog is temporarily rate-limited. Please try again shortly.",
                        retryAfterMs = backoff.remainingMs(),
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
                    backoff.record(error.retryAfterMs)
                }
                Result.failure(error)
            }
        }

        private suspend fun fetchCatalog(): Boolean {
            val cached = state.value as? ProvidedMediaCatalogLoadState.Loaded
            if (backoff.isRateLimited()) {
                return false
            }
            state.value = cached ?: ProvidedMediaCatalogLoadState.Loading
            return try {
                val result =
                    apiModelCatalogPort.fetchFalCatalogPage(
                        credential = "",
                        category = null,
                        query = null,
                        status = "active",
                    )
                state.value = ProvidedMediaCatalogLoadState.Loaded(models = result.models)
                true
            } catch (error: CancellationException) {
                throw error
            } catch (error: ApiModelCatalogException) {
                if (error.errorCode == ApiModelCatalogErrorCode.RATE_LIMITED) {
                    backoff.record(error.retryAfterMs)
                    state.value = cached ?: ProvidedMediaCatalogLoadState.Failed
                } else {
                    state.value = ProvidedMediaCatalogLoadState.Failed
                }
                false
            } catch (_: Exception) {
                state.value = ProvidedMediaCatalogLoadState.Failed
                false
            }
        }

        /** The currently visible catalog model ids, empty unless loaded. */
        fun currentModelIds(): Set<String> =
            (state.value as? ProvidedMediaCatalogLoadState.Loaded)
                ?.models
                ?.mapTo(HashSet()) { it.id }
                .orEmpty()
    }
