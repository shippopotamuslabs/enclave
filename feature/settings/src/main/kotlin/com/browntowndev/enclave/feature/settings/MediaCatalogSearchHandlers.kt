package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaCatalogUseCase
import com.browntowndev.enclave.application.usecase.settings.ProvidedMediaSearchOutcome
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val MILLIS_PER_SECOND = 1_000L
private const val ROUND_UP_OFFSET_MS = 999L

// Same range FalCatalogRateLimitBackoff.record enforces for retry-after values.
private const val MIN_RETRY_AFTER_MS = 1_000L
private const val MAX_RETRY_AFTER_MS = 15 * 60_000L
private const val SEARCH_FAILED_MESSAGE = "Couldn't search Fal models. Try again."

internal fun withSourceTabClampedSort(
    current: EnabledModelsTransientState,
    sourceTab: EnabledModelsSourceTabUi,
): EnabledModelsTransientState =
    current.copy(
        sourceTab = sourceTab,
        sortOption = current.sortOption.clampedTo(sourceTab),
    )

internal fun refreshProvidedMediaCatalog(
    scope: CoroutineScope,
    observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
    errorHandler: ViewModelErrorHandler,
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    enabledModelsTransient.update { it.copy(blockedMessage = null) }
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
            enabledModelsTransient.update {
                it.copy(blockedMessage = EnabledModelsBlockedReason.RefreshFailed)
            }
        }
    }
}

/** Tracks the active Fal search job and sequence number so stale results never overwrite newer ones. */
internal class MediaCatalogSearchCoordinator {
    private val sequence = AtomicLong(0L)
    private val activeJob = AtomicReference<Job?>(null)

    fun submit(
        scope: CoroutineScope,
        observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
        errorHandler: ViewModelErrorHandler,
        enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
    ) {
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
                    val update = runMediaSearch(observeProvidedMediaCatalog, errorHandler, snapshot)
                    applySearchUpdateIfCurrent(enabledModelsTransient, requestId, update)
                } finally {
                    resetLoadingIfCurrent(enabledModelsTransient, requestId)
                }
            }
        activeJob.getAndSet(job)?.cancel()
    }

    private fun applySearchUpdateIfCurrent(
        enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        requestId: Long,
        update: MediaSearchUpdate,
    ) {
        if (sequence.get() != requestId) return
        enabledModelsTransient.update { current ->
            current.copy(
                mediaSearch =
                    current.mediaSearch.copy(
                        status = update.status,
                        results = update.results ?: current.mediaSearch.results,
                        message = update.message,
                    ),
            )
        }
    }

    private fun resetLoadingIfCurrent(
        enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        requestId: Long,
    ) {
        if (sequence.get() != requestId) return
        enabledModelsTransient.update { current ->
            if (current.mediaSearch.status == MediaSearchStatusUi.LOADING) {
                current.copy(
                    mediaSearch =
                        current.mediaSearch.copy(
                            status =
                                if (current.mediaSearch.results.isNotEmpty()) {
                                    MediaSearchStatusUi.LOADED
                                } else {
                                    MediaSearchStatusUi.IDLE
                                },
                        ),
                )
            } else {
                current
            }
        }
    }

    private suspend fun runMediaSearch(
        observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
        errorHandler: ViewModelErrorHandler,
        snapshot: EnabledModelsTransientState,
    ): MediaSearchUpdate =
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
                        backoffUpdate(outcome.error.retryAfterMs ?: MILLIS_PER_SECOND)
                    } else {
                        MediaSearchUpdate(MediaSearchStatusUi.FAILED, null, SEARCH_FAILED_MESSAGE)
                    }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            errorHandler.handleSettingsFailure(
                operationName = "settings.enabledModels.mediaSearch",
                userMessage = SEARCH_FAILED_MESSAGE,
                cause = error,
                devMessage = "Unexpected Fal media search failure",
            )
            MediaSearchUpdate(MediaSearchStatusUi.FAILED, null, SEARCH_FAILED_MESSAGE)
        }

    private fun backoffUpdate(retryAfterMs: Long): MediaSearchUpdate {
        val coercedMs = retryAfterMs.coerceIn(MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS)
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
