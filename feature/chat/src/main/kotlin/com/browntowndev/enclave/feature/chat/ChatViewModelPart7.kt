package com.browntowndev.enclave.feature.chat

/**
 * Provider-auth and CAC session-start events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.onProviderAuthConnectClick(openUrl: (String) -> Unit) =
    providerAuthCoordinator.onConnectClick(vmScope, openUrl)

fun ChatViewModel.onProviderAuthBrowserOpenFailed(error: Exception) =
    providerAuthCoordinator.onBrowserOpenFailed(error)

fun ChatViewModel.onProviderAuthResume() = providerAuthCoordinator.onResume(vmScope)

fun ChatViewModel.onProviderAuthRetry() = providerAuthCoordinator.onRetry(vmScope)

fun ChatViewModel.onProviderAuthContinue() = providerAuthCoordinator.onContinue()

fun ChatViewModel.onCacChooserResume() = cacSessionCoordinator.refreshChooser(vmScope)

fun ChatViewModel.onCacChooserRetryEnvironmentsLoad() =
    cacSessionCoordinator.refreshChooser(vmScope, reloadEnvironments = true)

fun ChatViewModel.onCacStartSessionClick() = cacSessionCoordinator.requestStart()

fun ChatViewModel.onCacStartConfirmed() = cacSessionCoordinator.confirmStart(vmScope)
