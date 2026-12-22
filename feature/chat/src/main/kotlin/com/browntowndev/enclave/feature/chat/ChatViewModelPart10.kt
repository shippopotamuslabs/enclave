package com.browntowndev.enclave.feature.chat

/**
 * Sheet dismissal and repair actions split out of [ChatViewModel] so every Part
 * file stays under the TooManyFunctions threshold (ENC-1031).
 */

fun ChatViewModel.onOtherClick() {
    mutableModelOverrideSheetVisibleFlow().value = true
}

fun ChatViewModel.onDismissModelOverrideSheet() {
    mutableModelOverrideSheetVisibleFlow().value = false
}

fun ChatViewModel.dismissResponseStatsSheet() = chatTelemetryCoordinator.dismissResponseStats()

fun ChatViewModel.dismissChatStatsSheet() = chatTelemetryCoordinator.dismissChatStats()

fun ChatViewModel.onRepairOptionalPack() = optionalPackCoordinator.onRepair(vmScope)

fun ChatViewModel.onUnassignBrokenOptionalPack() = optionalPackCoordinator.onUnassign(vmScope)

fun ChatViewModel.onCacRepoConnectClick(openUrl: (String) -> Unit) =
    cacSessionCoordinator.onRepoConnectClick(vmScope, openUrl)

fun ChatViewModel.onCacRepoBrowserOpenFailed(error: Exception) = cacSessionCoordinator.onBrowserOpenFailed(error)

fun ChatViewModel.onProviderAuthCancel() = providerAuthCoordinator.onCancel()

fun ChatViewModel.onProviderAuthDismiss() = providerAuthCoordinator.onDismiss()
