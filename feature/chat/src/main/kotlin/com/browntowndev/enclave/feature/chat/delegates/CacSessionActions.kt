package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.CacPrTabUi
import com.browntowndev.enclave.feature.chat.ChatSessionDeps
import kotlinx.coroutines.CoroutineScope

/**
 * CAC session lifecycle actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395): start
 * confirmation, paywall and banner dismissal, workbench/working-diff
 * navigation, and session stop. Session state lives in
 * [CacSessionCoordinator].
 */
// ENC-1426 (TooManyFunctions): one-line coordinator forwards; the holder is the session action surface the route wires.
@Suppress("TooManyFunctions")
class CacSessionActions(
    private val sessionDeps: ChatSessionDeps,
    private val scope: CoroutineScope,
) {
    private val cacSessionCoordinator: CacSessionCoordinator
        get() = sessionDeps.cacSessionCoordinator

    fun onCacStartSessionClick() = cacSessionCoordinator.requestStart()

    fun onCacStartConfirmed() = cacSessionCoordinator.confirmStart(scope)

    fun onCacStartDismissed() = cacSessionCoordinator.dismissPendingSheets()

    fun onCacPaywallDismissed() = cacSessionCoordinator.dismissPendingSheets()

    fun onCacWorkbenchClick(onNavigateToWorkbench: () -> Unit) {
        cacSessionCoordinator.onCacAccessClick(onNavigateToWorkbench)
    }

    fun onCacWorkingDiffClick(
        chatId: String?,
        onNavigateToWorkingDiff: (String) -> Unit,
    ) {
        cacSessionCoordinator.onCacAccessClick {
            chatId?.let(onNavigateToWorkingDiff)
        }
    }

    fun onCacSessionStopClick() = cacSessionCoordinator.stopSession(scope)

    fun onCacSessionBannerDismiss() = cacSessionCoordinator.dismissBanner()

    fun onCacChangesClick() = cacSessionCoordinator.onChangesClick()

    fun onCacChangesSheetDismiss() = cacSessionCoordinator.onChangesSheetDismiss()

    fun onCacChangesSheetFileClick(
        chatId: String?,
        onNavigateToWorkingDiff: (String) -> Unit,
    ) {
        cacSessionCoordinator.onChangesSheetFileClick()
        onCacWorkingDiffClick(chatId, onNavigateToWorkingDiff)
    }

    fun onCacPrsClick(
        chatId: String?,
        onNavigateToPullRequest: (String, Int?) -> Unit,
    ) {
        cacSessionCoordinator.onPrsClick { number ->
            chatId?.let { onNavigateToPullRequest(it, number) }
        }
    }

    fun onCacPrSheetDismiss() = cacSessionCoordinator.onPrSheetDismiss()

    fun onCacPrSheetTabSelected(tab: CacPrTabUi) = cacSessionCoordinator.onPrSheetTabSelected(tab)

    fun onCacPrSheetRowClick(
        number: Int,
        chatId: String?,
        onNavigateToPullRequest: (String, Int?) -> Unit,
    ) {
        cacSessionCoordinator.onPrSheetRowClick()
        chatId?.let { onNavigateToPullRequest(it, number) }
    }

    /** Detail switcher return (ENC-1428): the PR sheet opens on the chat route. */
    fun onCacPrSheetOpenRequested() = cacSessionCoordinator.openPrSheet()

    fun onCacStepsClick() = cacSessionCoordinator.onStepsClick()

    fun onCacStepsSheetDismiss() = cacSessionCoordinator.onStepsSheetDismiss()

    fun onCacEnvironmentApprovalHandled() = cacSessionCoordinator.clearPendingEnvironmentApproval()
}
