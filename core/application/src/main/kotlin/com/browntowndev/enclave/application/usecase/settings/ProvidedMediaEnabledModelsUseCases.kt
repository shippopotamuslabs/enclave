package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.SetProvidedMediaModelEnabledOutcome
import com.browntowndev.enclave.domain.model.inference.ApiProvider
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
class ObserveProvidedMediaCatalogUseCase
    @Inject
    constructor(
        private val apiModelCatalogPort: ApiModelCatalogPort,
    ) {
        private val state = MutableStateFlow<ProvidedMediaCatalogLoadState>(ProvidedMediaCatalogLoadState.Loading)
        private val refreshMutex = Mutex()

        /** The current catalog load state. */
        val loadState: StateFlow<ProvidedMediaCatalogLoadState> = state.asStateFlow()

        /**
         * (Re)fetches the Fal catalog. Returns true on success. A transport
         * failure sets [ProvidedMediaCatalogLoadState.Failed] instead of
         * throwing, except cancellation which always propagates.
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

        /** Lock-held fetch body; callers must hold [refreshMutex]. */
        private suspend fun fetchCatalog(): Boolean {
            state.value = ProvidedMediaCatalogLoadState.Loading
            return try {
                val result =
                    apiModelCatalogPort.fetchModels(provider = ApiProvider.FAL, credential = "")
                state.value = ProvidedMediaCatalogLoadState.Loaded(models = result.models)
                true
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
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
