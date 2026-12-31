package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.ChatSessionDeps
import kotlinx.coroutines.CoroutineScope

/**
 * CAC GitHub repository-picker actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395). Picker state
 * lives in [CacSessionCoordinator].
 */
class CacRepoPickerActions(
    private val sessionDeps: ChatSessionDeps,
    private val scope: CoroutineScope,
) {
    private val cacSessionCoordinator: CacSessionCoordinator
        get() = sessionDeps.cacSessionCoordinator

    fun onCacRepoPickerBack() = cacSessionCoordinator.onRepoPickerBack()

    fun onCacRepoPickerContinueClick() = cacSessionCoordinator.onRepoPickerContinue(scope)

    fun onCacChooserRepositorySelected(repository: String) = cacSessionCoordinator.onRepositorySelected(repository)

    fun onCacChooserRepoRetry() = cacSessionCoordinator.onRepoRetry(scope)

    fun onCacRepoConnectClick(openUrl: (String) -> Unit) =
        cacSessionCoordinator.onRepoConnectClick(scope, openUrl)

    fun onCacRepoBrowserOpenFailed(error: Exception) = cacSessionCoordinator.onBrowserOpenFailed(error)
}
