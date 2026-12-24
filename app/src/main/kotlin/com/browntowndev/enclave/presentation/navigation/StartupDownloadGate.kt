package com.browntowndev.enclave.presentation.navigation

import com.browntowndev.enclave.domain.model.download.DownloadModelsResult

/**
 * Single startup download-gate predicate shared by cold-start routing
 * (`AppStartupState.Ready.initialRoute`) and post-onboarding navigation
 * (`EnclaveNavGraph`). Only initialization errors, an unresolved scan result,
 * or missing essential assets require the download screen.
 *
 * A user whose default chat assignment is an Enclave Cloud (Provided) model
 * can defer local downloads entirely (ENC-588): missing local assets never
 * gate entry. Initialization errors still gate, matching prior behaviour
 * for every other user.
 */
internal fun DownloadModelsResult?.requiresDownloadScreen(initializationError: String?): Boolean =
    initializationError != null || this == null || hasMissingEssentials

internal fun DownloadModelsResult?.requiresDownloadScreen(
    initializationError: String?,
    hasProvidedDefault: Boolean,
): Boolean =
    if (hasProvidedDefault && initializationError == null) {
        false
    } else {
        requiresDownloadScreen(initializationError)
    }
