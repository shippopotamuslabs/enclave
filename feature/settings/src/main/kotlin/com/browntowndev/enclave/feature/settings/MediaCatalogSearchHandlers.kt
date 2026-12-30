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

internal data class CatalogRefreshOutcome(
    val refreshed: Boolean,
    val markFailed: Boolean,
)

internal data class CatalogRefreshSpec(
    val tag: String,
    val failureTitle: String,
    val failureMessage: String,
)

internal fun runCatalogRefresh(
    scope: CoroutineScope,
    errorHandler: ViewModelErrorHandler,
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
    spec: CatalogRefreshSpec,
    refresh: suspend () -> CatalogRefreshOutcome,
) {
    scope.launch(
        errorHandler.settingsCoroutineExceptionHandler(spec.tag, spec.failureTitle, spec.failureMessage),
    ) {
        val outcome = refresh()
        if (outcome.markFailed) {
            markRefreshFailedIfUnblocked(enabledModelsTransient)
        } else if (outcome.refreshed) {
            clearRefreshFailedIfPresent(enabledModelsTransient)
        }
    }
}

internal fun refreshProvidedMediaCatalog(
    scope: CoroutineScope,
    observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
    errorHandler: ViewModelErrorHandler,
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    runCatalogRefresh(
        scope = scope,
        errorHandler = errorHandler,
        enabledModelsTransient = enabledModelsTransient,
        spec =
            CatalogRefreshSpec(
                tag = "settings.enabledModels.mediaRetryCatalog",
                failureTitle = "Failed to load models",
                failureMessage = "Couldn't reload the media catalog.",
            ),
    ) {
        val refreshed = observeProvidedMediaCatalog.refresh()
        val isLoaded = observeProvidedMediaCatalog.loadState.value is ProvidedMediaCatalogLoadState.Loaded
        CatalogRefreshOutcome(refreshed = refreshed, markFailed = !refreshed && isLoaded)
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
                var cancellation: CancellationException? = null
                val update: MediaSearchUpdate? =
                    try {
                        runMediaSearch(snapshot)
                    } catch (error: CancellationException) {
                        cancellation = error
                        null
                    }
                finishSearchIfCurrent(requestId, snapshot.mediaSearch, update)
                cancellation?.let { throw it }
            }
        activeJob.getAndSet(job)?.cancel()
    }

    private fun finishSearchIfCurrent(
        requestId: Long,
        snapshotSearch: MediaSearchUiState,
        update: MediaSearchUpdate?,
    ) {
        if (sequence.get() != requestId) return
        if (update != null) {
            finishWith(snapshotSearch, update)
        } else {
            finishAbandoned()
        }
    }

    private fun finishWith(
        snapshotSearch: MediaSearchUiState,
        update: MediaSearchUpdate,
    ) {
        enabledModelsTransient.update { current ->
            nextFinishedState(current, snapshotSearch, update)
        }
    }

    private fun finishAbandoned() {
        enabledModelsTransient.update { current ->
            if (current.mediaSearch.status != MediaSearchStatusUi.LOADING) {
                current
            } else if (current.mediaSearch.results.isNotEmpty()) {
                current.copy(mediaSearch = current.mediaSearch.copy(status = MediaSearchStatusUi.LOADED))
            } else {
                current.copy(mediaSearch = current.mediaSearch.copy(status = MediaSearchStatusUi.IDLE))
            }
        }
    }

    private fun nextFinishedState(
        current: EnabledModelsTransientState,
        snapshotSearch: MediaSearchUiState,
        update: MediaSearchUpdate,
    ): EnabledModelsTransientState {
        // Filters edited mid-flight make this submit stale: never show
        // its results under the new filters; fall back to IDLE.
        if (!filtersChanged(current.mediaSearch, snapshotSearch)) {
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
        return current.copy(
            mediaSearch = current.mediaSearch.copy(status = MediaSearchStatusUi.IDLE, message = null),
        )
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
