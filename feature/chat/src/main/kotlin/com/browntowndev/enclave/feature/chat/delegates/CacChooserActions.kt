package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.CacChooserModeUi
import com.browntowndev.enclave.feature.chat.ChatSessionDeps
import kotlinx.coroutines.CoroutineScope

/**
 * CAC environment-chooser actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395): opening the
 * chooser and picking an environment. Session state lives in
 * [CacSessionCoordinator].
 */
// ENC-1494: one-line coordinator forwards mirroring CacSessionActions.
@Suppress("TooManyFunctions")
class CacChooserActions(
    private val sessionDeps: ChatSessionDeps,
    private val scope: CoroutineScope,
) {
    private val cacSessionCoordinator: CacSessionCoordinator
        get() = sessionDeps.cacSessionCoordinator

    fun onCacRemoteSessionClick() = cacSessionCoordinator.openChooser(scope)

    fun onCacChooserEnvironmentSelected(environment: String) = cacSessionCoordinator.onEnvironmentSelected(environment)

    fun onCacChooserSearchQueryChange(query: String) = cacSessionCoordinator.onChooserSearchQueryChange(query)

    fun onCacFromGitHubClick() = cacSessionCoordinator.onFromGitHubClicked()

    fun onCacChooserDismiss() = cacSessionCoordinator.dismissChooser()

    fun onCacChooserResume() = cacSessionCoordinator.refreshChooser(scope)

    fun onCacChooserRetryEnvironmentsLoad() =
        cacSessionCoordinator.refreshChooser(scope, reloadEnvironments = true)

    fun onCacChooserEnvironmentDrillDown(environment: String) =
        cacSessionCoordinator.onEnvironmentDrillDown(scope, environment)

    fun onCacChooserDrillDownBack() = cacSessionCoordinator.onDrillDownBack()

    fun onCacChooserModeSelected(mode: CacChooserModeUi) = cacSessionCoordinator.onChooserModeSelected(mode)

    fun onCacChooserBranchSelected(branch: String) = cacSessionCoordinator.onChooserBranchSelected(branch)

    fun onCacChooserCheckpointSelected(checkpointId: String) =
        cacSessionCoordinator.onChooserCheckpointSelected(checkpointId)

    fun onCacChooserRetryBranchesLoad() = cacSessionCoordinator.onRetryBranchesLoad(scope)

    fun onCacChooserRetryCheckpointsLoad() = cacSessionCoordinator.onRetryCheckpointsLoad(scope)

    fun onCacChooserRetryRestore() = cacSessionCoordinator.onRetryRestore(scope)
}
