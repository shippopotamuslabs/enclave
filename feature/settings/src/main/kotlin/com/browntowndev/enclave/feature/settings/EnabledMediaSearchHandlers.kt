package com.browntowndev.enclave.feature.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Provided-media search forwards (ENC-1438 extraction from [EnabledModelsHandlers]):
 * media tab search/filter state plus its catalog retry over the shared transient flow.
 */
internal class EnabledMediaSearchHandlers(
    private val scope: CoroutineScope,
    private val enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
    private val assignmentsDelegate: SettingsAssignmentsDelegate,
) {
    fun onRetryProvidedMediaCatalog() = assignmentsDelegate.onRetryProvidedMediaCatalog(scope, enabledModelsTransient)

    fun onMediaSearchQueryChange(query: String) = assignmentsDelegate.onMediaSearchQueryChange(enabledModelsTransient, query)

    fun onMediaSearchCategoryChange(category: String?) = assignmentsDelegate.onMediaSearchCategoryChange(enabledModelsTransient, category)

    fun onMediaSearchStatusFilterChange(statusFilter: String) =
        assignmentsDelegate.onMediaSearchStatusFilterChange(enabledModelsTransient, statusFilter)

    fun onMediaSearchSubmit() = assignmentsDelegate.onMediaSearchSubmit(scope, enabledModelsTransient)
}
