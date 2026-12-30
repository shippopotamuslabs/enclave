package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.application.usecase.media.FalCatalogCallOutcome
import com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.SetProvidedMediaModelEnabledOutcome
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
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

        /**
         * Records a per-model enabled override without seeding an authoritative
         * allowlist from a partial catalog page.
         */
        suspend fun setOverride(
            modelId: String,
            enabled: Boolean,
        ): SetProvidedMediaModelEnabledOutcome {
            val normalized = modelId.trim()
            if (normalized.isEmpty()) {
                return SetProvidedMediaModelEnabledOutcome.InvalidModelId
            }
            providedMediaEnabledModelsPort.setModelDisabledOverride(
                modelId = normalized,
                disabled = !enabled,
            )
            return SetProvidedMediaModelEnabledOutcome.Updated
        }
    }

/** Distinct search outcome distinguishing local backoff (not attempted) from attempted failures. */
sealed interface ProvidedMediaSearchOutcome {
    data class Loaded(
        val models: List<DiscoveredApiModel>,
    ) : ProvidedMediaSearchOutcome

    data class BackoffActive(
        val retryAfterMs: Long,
    ) : ProvidedMediaSearchOutcome

    data class Failed(
        val error: ApiModelCatalogException,
    ) : ProvidedMediaSearchOutcome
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
        ): ProvidedMediaSearchOutcome =
            when (
                val outcome =
                    backoff.runGuarded(credential = "") {
                        apiModelCatalogPort.fetchFalCatalogPage(
                            credential = "",
                            category = category,
                            query = query.trim().takeIf { it.isNotBlank() },
                            status = status,
                        ).models
                    }
            ) {
                is FalCatalogCallOutcome.Success -> ProvidedMediaSearchOutcome.Loaded(outcome.value)
                is FalCatalogCallOutcome.BackoffActive -> ProvidedMediaSearchOutcome.BackoffActive(outcome.remainingMs)
                is FalCatalogCallOutcome.Failed -> ProvidedMediaSearchOutcome.Failed(outcome.error)
            }

        private suspend fun fetchCatalog(): Boolean {
            val cached = state.value as? ProvidedMediaCatalogLoadState.Loaded
            state.value = cached ?: ProvidedMediaCatalogLoadState.Loading
            return try {
                when (
                    val outcome =
                        backoff.runGuarded(credential = "") {
                            apiModelCatalogPort.fetchFalCatalogPage(
                                credential = "",
                                category = null,
                                query = null,
                                status = "active",
                            ).models
                        }
                ) {
                    is FalCatalogCallOutcome.Success -> {
                        state.value = ProvidedMediaCatalogLoadState.Loaded(models = outcome.value)
                        true
                    }
                    is FalCatalogCallOutcome.BackoffActive -> {
                        state.value = cached ?: ProvidedMediaCatalogLoadState.Failed
                        false
                    }
                    is FalCatalogCallOutcome.Failed -> {
                        state.value =
                            if (outcome.error.errorCode == ApiModelCatalogErrorCode.RATE_LIMITED) {
                                cached ?: ProvidedMediaCatalogLoadState.Failed
                            } else {
                                ProvidedMediaCatalogLoadState.Failed
                            }
                        false
                    }
                }
            } finally {
                if (state.value === ProvidedMediaCatalogLoadState.Loading) {
                    state.value = ProvidedMediaCatalogLoadState.Failed
                }
            }
        }

        /** The currently visible catalog model ids, empty unless loaded. */
        fun currentModelIds(): Set<String> =
            (state.value as? ProvidedMediaCatalogLoadState.Loaded)
                ?.models
                ?.mapTo(HashSet()) { it.id }
                .orEmpty()
    }
