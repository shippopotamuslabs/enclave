package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.Message
import kotlinx.coroutines.flow.map

/**
 * CAC session and tool-confirmation events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.onCacStartDismissed() = cacSessionCoordinator.dismissPendingSheets()

fun ChatViewModel.onCacPaywallDismissed() = cacSessionCoordinator.dismissPendingSheets()

fun ChatViewModel.onCacWorkbenchClick(onNavigateToWorkbench: () -> Unit) {
    cacSessionCoordinator.onCacAccessClick(onNavigateToWorkbench)
}

fun ChatViewModel.onCacWorkingDiffClick(
    chatId: String?,
    onNavigateToWorkingDiff: (String) -> Unit,
) {
    cacSessionCoordinator.onCacAccessClick {
        chatId?.let(onNavigateToWorkingDiff)
    }
}

fun ChatViewModel.onCacSessionStopClick() = cacSessionCoordinator.stopSession(vmScope)

fun ChatViewModel.onCacSessionBannerDismiss() = cacSessionCoordinator.dismissBanner()

fun ChatViewModel.onCacEnvironmentApprovalHandled() = cacSessionCoordinator.clearPendingEnvironmentApproval()

fun ChatViewModel.onApproveOutboundToolConfirmation(requestId: String) {
    resolveOutboundToolConfirmation(requestId = requestId, approved = true)
}

fun ChatViewModel.onDenyOutboundToolConfirmation(requestId: String) {
    resolveOutboundToolConfirmation(requestId = requestId, approved = false)
}

internal fun ChatViewModel.mapToChatMessageForTesting(message: Message): ChatMessage =
    chatMessageUiMapper.map(message, modelDisplayNamesFlow.value)
