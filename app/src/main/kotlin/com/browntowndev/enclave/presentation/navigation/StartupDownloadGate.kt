package com.browntowndev.enclave.presentation.navigation

import com.browntowndev.enclave.domain.model.download.DownloadModelsResult

/**
 * Single startup download-gate predicate shared by cold-start routing
 * (`AppStartupState.Ready.initialRoute`) and post-onboarding navigation
 * (`EnclaveNavGraph`). Only initialization errors, an unresolved scan result,
 * or missing essential assets require the download screen.
 */
internal fun DownloadModelsResult?.requiresDownloadScreen(initializationError: String?): Boolean =
    initializationError != null || this == null || hasMissingEssentials
