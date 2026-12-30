package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaCatalogUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for the assignment dialog transient state
 * (ENC-525) and the Enabled Models transient state (ENC-644), both
 * owned by the Model Configuration destination.
 *
 * The settings main screen opens the assignment dialog on
 * [SettingsViewModel] and then navigates to the Model Configuration
 * destination, which reads the same dialog state. Holding the flow
 * here (instead of per-ViewModel instances) keeps that handoff
 * identical to the pre-split graph-scoped ViewModel, while
 * [ModelConfigurationViewModel] stays destination-scoped.
 * [SettingsViewModel.onCleared] resets the holder when the settings
 * graph is popped, matching the old graph-scoped lifetime. The
 * settings-wide snackbar channel stays in [ByokConfigureStateHolder]
 * (slice-1 design) and is not duplicated here.
 *
 * The holder also owns the single media-search coordinator over
 * [enabledModelsTransient], so a coordinator from a cleared
 * destination can never overwrite a newer search after re-entry.
 *
 * Lifetime precondition: the MAIN destination composes the
 * graph-scoped [SettingsViewModel] before any configure destination
 * reads this holder, and [SettingsViewModel.onCleared] owns [reset].
 * The holder outlives a destination-scoped configure ViewModel, so a
 * graph pop with in-flight configure delegate work can leave stale
 * transient state for the next settings entry. The main screen
 * overwrites the dialog state before configure opens again, so the
 * residual exposure is stale discovery state.
 */
@Singleton
internal class AssignmentStateHolder
    @Inject
    constructor(
        observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
        errorHandler: ViewModelErrorHandler,
    ) {
        val assignmentsState = MutableStateFlow(AssignmentDialogTransientState())

        val enabledModelsTransient = MutableStateFlow(EnabledModelsTransientState())

        private val mediaSearchCoordinator =
            MediaCatalogSearchCoordinator(
                observeProvidedMediaCatalog = observeProvidedMediaCatalog,
                errorHandler = errorHandler,
                enabledModelsTransient = enabledModelsTransient,
            )

        fun submitMediaSearch(scope: CoroutineScope) {
            mediaSearchCoordinator.submit(scope)
        }

        fun reset() {
            assignmentsState.value = AssignmentDialogTransientState()
            enabledModelsTransient.value = EnabledModelsTransientState()
        }
    }
