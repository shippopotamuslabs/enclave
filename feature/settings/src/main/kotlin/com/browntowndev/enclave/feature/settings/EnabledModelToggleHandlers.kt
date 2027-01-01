package com.browntowndev.enclave.feature.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Enabled-model toggle forwards (ENC-1438 extraction from [EnabledModelsHandlers]):
 * per-kind enabled-flag toggles over the shared transient flow.
 */
internal class EnabledModelToggleHandlers(
    private val scope: CoroutineScope,
    private val enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
    private val assignmentsDelegate: SettingsAssignmentsDelegate,
) {
    fun onToggleEnabledModel(
        modelId: String,
        enabled: Boolean,
    ) = assignmentsDelegate.onToggleEnabledModel(
        scope,
        enabledModelsTransient,
        modelId,
        enabled,
    )

    fun onToggleByokModelEnabled(
        configId: String,
        enabled: Boolean,
    ) = assignmentsDelegate.onToggleByokModelEnabled(
        scope,
        enabledModelsTransient,
        configId,
        enabled,
    )

    fun onToggleLocalModelEnabled(
        configId: String,
        enabled: Boolean,
    ) = assignmentsDelegate.onToggleLocalModelEnabled(
        scope,
        enabledModelsTransient,
        configId,
        enabled,
    )

    fun onToggleProvidedMediaModelEnabled(
        modelId: String,
        enabled: Boolean,
    ) = assignmentsDelegate.onToggleProvidedMediaModelEnabled(
        scope,
        enabledModelsTransient,
        modelId,
        enabled,
    )
}
