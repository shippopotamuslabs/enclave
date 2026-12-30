package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaCatalogUseCase
import com.browntowndev.enclave.application.usecase.settings.ProvidedMediaSearchOutcome
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MILLIS_PER_SECOND = 1_000L
private const val ROUND_UP_OFFSET_MS = 999L

internal fun withSourceTabClampedSort(
    current: EnabledModelsTransientState,
    sourceTab: EnabledModelsSourceTabUi,
): EnabledModelsTransientState =
    current.copy(
        sourceTab = sourceTab,
        sortOption =
            current.sortOption.takeIf { it.sort in allowedEnabledModelsSortFields(sourceTab) }
                ?: EnabledModelsSortOptionUi.NAME_ASCENDING,
    )

internal fun submitProvidedMediaSearch(
    scope: CoroutineScope,
    observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
    errorHandler: ViewModelErrorHandler,
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    val snapshot = enabledModelsTransient.value
    enabledModelsTransient.update {
        it.copy(
            mediaSearchStatus = MediaSearchStatusUi.LOADING,
            mediaSearchMessage = null,
            blockedMessage = null,
        )
    }
    scope.launch(
        errorHandler.settingsCoroutineExceptionHandler(
            "settings.enabledModels.mediaSearch",
            "Search failed",
            "Couldn't search the media catalog.",
        ),
    ) {
        when (
            val outcome =
                observeProvidedMediaCatalog.search(
                    query = snapshot.mediaSearchQuery,
                    category = snapshot.mediaSearchCategory,
                    status = snapshot.mediaSearchStatusFilter,
                )
        ) {
            is ProvidedMediaSearchOutcome.Loaded ->
                enabledModelsTransient.update {
                    it.copy(
                        mediaSearchStatus = MediaSearchStatusUi.LOADED,
                        mediaSearchResults = outcome.models,
                        mediaSearchMessage = null,
                    )
                }
            is ProvidedMediaSearchOutcome.BackoffActive -> {
                val seconds = ((outcome.retryAfterMs + ROUND_UP_OFFSET_MS) / MILLIS_PER_SECOND).coerceAtLeast(1L)
                enabledModelsTransient.update {
                    it.copy(
                        mediaSearchStatus = MediaSearchStatusUi.BACKOFF,
                        mediaSearchMessage = "Rate limited by Fal. Try again in ${seconds}s.",
                    )
                }
            }
            is ProvidedMediaSearchOutcome.Failed ->
                enabledModelsTransient.update {
                    it.copy(
                        mediaSearchStatus = MediaSearchStatusUi.FAILED,
                        mediaSearchMessage = "Couldn't search Fal models. Try again.",
                    )
                }
        }
    }
}
