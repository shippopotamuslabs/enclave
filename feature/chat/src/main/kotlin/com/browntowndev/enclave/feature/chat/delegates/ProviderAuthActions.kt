package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.ChatSessionDeps
import kotlinx.coroutines.CoroutineScope

/**
 * Provider-auth card actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395): connect,
 * resume, retry, continue, cancel, and dismiss. Auth state lives in
 * [ProviderAuthCoordinator].
 */
class ProviderAuthActions(
    private val sessionDeps: ChatSessionDeps,
    private val scope: CoroutineScope,
) {
    private val providerAuthCoordinator: ProviderAuthCoordinator
        get() = sessionDeps.providerAuthCoordinator

    fun onProviderAuthConnectClick(openUrl: (String) -> Unit) =
        providerAuthCoordinator.onConnectClick(scope, openUrl)

    fun onProviderAuthBrowserOpenFailed(error: Exception) =
        providerAuthCoordinator.onBrowserOpenFailed(error)

    fun onProviderAuthResume() = providerAuthCoordinator.onResume(scope)

    fun onProviderAuthRetry() = providerAuthCoordinator.onRetry(scope)

    fun onProviderAuthContinue() = providerAuthCoordinator.onContinue()

    fun onProviderAuthCancel() = providerAuthCoordinator.onCancel()

    fun onProviderAuthDismiss() = providerAuthCoordinator.onDismiss()
}
