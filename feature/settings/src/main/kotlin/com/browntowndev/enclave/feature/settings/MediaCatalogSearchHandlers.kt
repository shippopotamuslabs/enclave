package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff
import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaCatalogUseCase
import com.browntowndev.enclave.application.usecase.settings.ProvidedMediaSearchOutcome
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val MILLIS_PER_SECOND = 1_000L
private const val ROUND_UP_OFFSET_MS = 999L
private const val SEARCH_FAILED_MESSAGE = "Couldn't search Fal models. Try again."

/** Sets RefreshFailed unless a toggle block (or other reason) is already showing. */
internal fun markRefreshFailedIfUnblocked(
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    enabledModelsTransient.update { current ->
        if (
            current.blockedMessage == null || current.blockedMessage == EnabledModelsBlockedReason.RefreshFailed
        ) {
            current.copy(blockedMessage = EnabledModelsBlockedReason.RefreshFailed)
        } else {
            current
        }
    }
}

/** Clears RefreshFailed on success, leaving any toggle block untouched. */
internal fun clearRefreshFailedIfPresent(
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    enabledModelsTransient.update { current ->
        if (current.blockedMessage == EnabledModelsBlockedReason.RefreshFailed) {
            current.copy(blockedMessage = null)
        } else {
            current
        }
    }
}

internal fun refreshProvidedMediaCatalog(
    scope: CoroutineScope,
    observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
    errorHandler: ViewModelErrorHandler,
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    scope.launch(
        errorHandler.settingsCoroutineExceptionHandler(
            "settings.enabledModels.mediaRetryCatalog",
            "Failed to load models",
            "Couldn't reload the media catalog.",
        ),
    ) {
        val refreshed = observeProvidedMediaCatalog.refresh()
        val isLoaded = observeProvidedMediaCatalog.loadState.value is ProvidedMediaCatalogLoadState.Loaded
        if (!refreshed && isLoaded) {
            markRefreshFailedIfUnblocked(enabledModelsTransient)
        } else if (refreshed) {
            clearRefreshFailedIfPresent(enabledModelsTransient)
        }
    }
}

/** Tracks the active Fal search job and sequence number so stale results never overwrite newer ones. */
internal class MediaCatalogSearchCoordinator(
    private val observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
    private val errorHandler: ViewModelErrorHandler,
    private val enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    private val sequence = AtomicLong(0L)
    private val activeJob = AtomicReference<Job?>(null)

    fun submit(scope: CoroutineScope) {
        val requestId = sequence.incrementAndGet()
        val snapshot = enabledModelsTransient.value
        enabledModelsTransient.update {
            it.copy(
                mediaSearch = it.mediaSearch.copy(status = MediaSearchStatusUi.LOADING, message = null),
                blockedMessage = null,
            )
        }
        val job =
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.enabledModels.mediaSearch",
                    "Search failed",
                    "Couldn't search the media catalog.",
                ),
            ) {
                try {
                    val update = runMediaSearch(snapshot)
                    finishSearchIfCurrent(requestId, snapshot.mediaSearch, update)
                } finally {
                    finishSearchIfCurrent(requestId, snapshot.mediaSearch, null)
                }
            }
        activeJob.getAndSet(job)?.cancel()
    }

    private fun finishSearchIfCurrent(
        requestId: Long,
        snapshotSearch: MediaSearchUiState,
        update: MediaSearchUpdate?,
    ) {
        if (sequence.get() != requestId) return
        enabledModelsTransient.update { current ->
            nextSearchState(current, snapshotSearch, update)
        }
    }

    private fun nextSearchState(
        current: EnabledModelsTransientState,
        snapshotSearch: MediaSearchUiState,
        update: MediaSearchUpdate?,
    ): EnabledModelsTransientState {
        // Filters edited mid-flight make this submit stale: never show
        // its results under the new filters; fall back to IDLE.
        if (update != null && !filtersChanged(current.mediaSearch, snapshotSearch)) {
            return current.copy(
                mediaSearch =
                    current.mediaSearch.copy(
                        status = update.status,
                        results = update.results ?: current.mediaSearch.results,
                        message = update.message,
                    ),
            )
        }
        if (current.mediaSearch.status != MediaSearchStatusUi.LOADING) return current
        return if (update != null) {
            current.copy(
                mediaSearch = current.mediaSearch.copy(status = MediaSearchStatusUi.IDLE, message = null),
            )
        } else if (current.mediaSearch.results.isNotEmpty()) {
            current.copy(mediaSearch = current.mediaSearch.copy(status = MediaSearchStatusUi.LOADED))
        } else {
            current.copy(mediaSearch = current.mediaSearch.copy(status = MediaSearchStatusUi.IDLE))
        }
    }

    private fun filtersChanged(
        current: MediaSearchUiState,
        snapshot: MediaSearchUiState,
    ): Boolean =
        current.query != snapshot.query ||
            current.category != snapshot.category ||
            current.statusFilter != snapshot.statusFilter

    private suspend fun runMediaSearch(snapshot: EnabledModelsTransientState): MediaSearchUpdate =
        try {
            when (
                val outcome =
                    observeProvidedMediaCatalog.search(
                        query = snapshot.mediaSearch.query,
                        category = snapshot.mediaSearch.category,
                        status = snapshot.mediaSearch.statusFilter,
                    )
            ) {
                is ProvidedMediaSearchOutcome.Loaded ->
                    MediaSearchUpdate(
                        status = MediaSearchStatusUi.LOADED,
                        results = outcome.models.map(::toMediaSearchRowUi),
                        message = null,
                    )
                is ProvidedMediaSearchOutcome.BackoffActive -> backoffUpdate(outcome.retryAfterMs)
                is ProvidedMediaSearchOutcome.Failed ->
                    if (outcome.error.errorCode == ApiModelCatalogErrorCode.RATE_LIMITED) {
                        backoffUpdate(outcome.error.retryAfterMs ?: FalCatalogRateLimitBackoff.DEFAULT_BACKOFF_MS)
                    } else {
                        MediaSearchUpdate(MediaSearchStatusUi.FAILED, null, SEARCH_FAILED_MESSAGE)
                    }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            currentCoroutineContext().ensureActive()
            errorHandler.handleSettingsFailure(
                operationName = "settings.enabledModels.mediaSearch",
                userMessage = SEARCH_FAILED_MESSAGE,
                cause = error,
                devMessage = "Unexpected Fal media search failure",
            )
            MediaSearchUpdate(MediaSearchStatusUi.FAILED, null, SEARCH_FAILED_MESSAGE)
        }

    private fun backoffUpdate(retryAfterMs: Long): MediaSearchUpdate {
        val coercedMs =
            retryAfterMs.coerceIn(
                FalCatalogRateLimitBackoff.MIN_BACKOFF_MS,
                FalCatalogRateLimitBackoff.MAX_BACKOFF_MS,
            )
        val seconds = ((coercedMs + ROUND_UP_OFFSET_MS) / MILLIS_PER_SECOND).coerceAtLeast(1L)
        return MediaSearchUpdate(
            status = MediaSearchStatusUi.BACKOFF,
            results = null,
            message = "Rate limited by Fal. Try again in ${seconds}s.",
        )
    }

    private data class MediaSearchUpdate(
        val status: MediaSearchStatusUi,
        val results: List<EnabledModelUi>?,
        val message: String?,
    )
}
