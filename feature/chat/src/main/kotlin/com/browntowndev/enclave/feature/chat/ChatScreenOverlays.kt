// ENC-1428 (TooManyFunctions): one cohesive chat-overlays surface (share, chooser, CAC sheets, council, swap); splitting would scatter one host's sections.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentPickerChrome
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionBottomSheet
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionTab
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.components.CacSessionChooserBottomSheet
import com.browntowndev.enclave.feature.chat.components.CacChangesBottomSheet
import com.browntowndev.enclave.feature.chat.components.CacPrListBottomSheet
import com.browntowndev.enclave.feature.chat.components.CacStepsBottomSheet
import com.browntowndev.enclave.feature.chat.components.LiveVoiceOverlay
import com.browntowndev.enclave.feature.chat.components.ShareBottomSheet

// ENC-1437 (LongParameterList, kept): ChatOverlays hoisted surface mirrors ChatScreen's kept contract and forwards each sheet callback once.
@Suppress("LongParameterList")
@Composable
internal fun ChatOverlays(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
    onShareTurn: () -> Unit,
    onShareFullChat: () -> Unit,
    onDismissShareSheet: () -> Unit,
    onDismissModelOverrideSheet: () -> Unit,
    onModelOverrideSelected: (
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
    onEndLiveVoice: () -> Unit,
    onToggleLiveVoiceMute: () -> Unit,
    onDismissCouncilSeatPicker: () -> Unit = {},
    onCouncilSeatSelected: (
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit = {},
    onConfirmSeatDefault: () -> Unit = {},
    onDismissSeatDefault: () -> Unit = {},
    onConfirmSwapDefault: () -> Unit = {},
    onDismissSwapDefault: () -> Unit = {},
) {
    ShareBottomSheet(
        shareState = uiState.shareState,
        onShareTurn = onShareTurn,
        onShareFullChat = onShareFullChat,
        onDismiss = onDismissShareSheet,
    )

    uiState.cacSession.chooser?.let { chooser ->
        CacSessionChooserBottomSheet(
            chooser = chooser,
            onEnvironmentSelected = cacSessionActions.onChooserEnvironmentSelected,
            onStartClick = cacSessionActions.onChooserStartClick,
            onDismiss = cacSessionActions.onChooserDismiss,
            repoPickerActions = cacSessionActions.repoPickerActions,
            onSearchQueryChange = cacSessionActions.onChooserSearchQueryChange,
            onFromGitHubClick = cacSessionActions.onFromGitHubClick,
            onRepoPickerBack = cacSessionActions.onRepoPickerBack,
            onRepoPickerContinueClick = cacSessionActions.onRepoPickerContinueClick,
            onManualEnvironmentClick = cacSessionActions.onManualEnvironmentClick,
            onChooserResume = cacSessionActions.onChooserResume,
            onRetryEnvironmentsLoad = cacSessionActions.onChooserRetryEnvironmentsLoad,
        )
    }

    CacSheetsIfVisible(uiState = uiState, cacSessionActions = cacSessionActions)

    CouncilSeatOverlays(
        uiState = uiState, onDismissCouncilSeatPicker = onDismissCouncilSeatPicker,
        onCouncilSeatSelected = onCouncilSeatSelected, onConfirmSeatDefault = onConfirmSeatDefault,
        onDismissSeatDefault = onDismissSeatDefault,
    )
    ChatSwapOverlays(
        uiState = uiState, onConfirmSwapDefault = onConfirmSwapDefault,
        onDismissSwapDefault = onDismissSwapDefault,
    )

    if (uiState.isModelOverrideSheetVisible) {
        AssignmentSelectionBottomSheet(
            slotLabel = "Other",
            localAssets = uiState.modelOverrideSheetLocalAssets,
            apiAssets = uiState.modelOverrideSheetApiAssets,
            providedAssets = uiState.modelOverrideSheetProvidedAssets,
            initialSelection = uiState.modelOverrideSheetSelectedSelection,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            initialTab = uiState.modelOverrideSheetSelectedSelection.initialOverrideTab(),
            chrome = AssignmentPickerChrome.Chat,
            headerTitle = "Choose Model",
            onDismiss = onDismissModelOverrideSheet,
            onSelect = onModelOverrideSelected,
        )
    }

    if (uiState.liveVoiceState !is LiveVoiceUiState.Idle) {
        LiveVoiceOverlay(
            modifier = Modifier.fillMaxSize(),
            state = uiState.liveVoiceState,
            onEnd = onEndLiveVoice,
            onToggleMute = onToggleLiveVoiceMute,
        )
    }
}

@Composable
internal fun CacSheetsIfVisible(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
) {
    CacStepsSheetIfVisible(uiState = uiState, cacSessionActions = cacSessionActions)
    CacChangesSheetIfVisible(uiState = uiState, cacSessionActions = cacSessionActions)
    CacPrSheetIfVisible(uiState = uiState, cacSessionActions = cacSessionActions)
}

@Composable
internal fun CacPrSheetIfVisible(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
) {
    uiState.cacSession.prSheet.takeIf { it.visible && uiState.cacSession.access == CacAccessUi.Live }?.let { prSheet ->
        CacPrListBottomSheet(
            prSheet = prSheet,
            onDismiss = cacSessionActions.onPrSheetDismiss,
            onTabSelected = cacSessionActions.onPrSheetTabSelected,
            onRowClick = { number -> cacSessionActions.onPullRequestClick(number) },
        )
    }
}

@Composable
internal fun CacChangesSheetIfVisible(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
) {
    uiState.cacSession.changesSheet.takeIf { it.visible && uiState.cacSession.access == CacAccessUi.Live }?.let { changes ->
        CacChangesBottomSheet(
            changes = changes,
            onDismiss = cacSessionActions.onChangesSheetDismiss,
            onFileClick = cacSessionActions.onChangesSheetFileClick,
        )
    }
}

@Composable
internal fun CacStepsSheetIfVisible(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
) {
    uiState.cacSession.stepsSheet.takeIf { it.visible && uiState.cacSession.access == CacAccessUi.Live }?.let { steps ->
        CacStepsBottomSheet(
            steps = steps,
            onDismiss = cacSessionActions.onStepsSheetDismiss,
        )
    }
}

private fun com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection?.initialOverrideTab():
    AssignmentSelectionTab =
    when (this) {
        is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Local ->
            AssignmentSelectionTab.Local
        is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Api ->
            AssignmentSelectionTab.Api
        else -> AssignmentSelectionTab.Provided
    }

@Composable
internal fun CouncilSeatOverlays(
    uiState: ChatUiState,
    onDismissCouncilSeatPicker: () -> Unit,
    onCouncilSeatSelected: (
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
    onConfirmSeatDefault: () -> Unit,
    onDismissSeatDefault: () -> Unit,
) {
    uiState.councilSeatPicker?.let { picker ->
        AssignmentSelectionBottomSheet(
            slotLabel = picker.slotLabel,
            localAssets = uiState.modelOverrideSheetLocalAssets,
            apiAssets = uiState.modelOverrideSheetApiAssets,
            providedAssets = uiState.modelOverrideSheetProvidedAssets,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            initialTab = AssignmentSelectionTab.Provided,
            chrome = AssignmentPickerChrome.Chat,
            onDismiss = onDismissCouncilSeatPicker,
            onSelect = onCouncilSeatSelected,
        )
    }
    uiState.pendingSeatDefaultPrompt?.let { prompt ->
        CouncilSeatDefaultDialog(
            prompt = prompt,
            onConfirm = onConfirmSeatDefault,
            onDismiss = onDismissSeatDefault,
        )
    }
}

@Composable
internal fun ChatSwapOverlays(
    uiState: ChatUiState,
    onConfirmSwapDefault: () -> Unit,
    onDismissSwapDefault: () -> Unit,
) {
    uiState.pendingSwapDefaultPrompt?.let { prompt ->
        ChatSwapDefaultDialog(
            prompt = prompt,
            onConfirm = onConfirmSwapDefault,
            onDismiss = onDismissSwapDefault,
        )
    }
}

/** Copy bundle for [MakeDefaultPromptDialog], keeping its parameter list under the Detekt threshold. */
internal data class MakeDefaultPromptCopy(
    val title: String,
    val body: String,
    val confirmText: String,
    val dismissText: String,
)

@Composable
internal fun MakeDefaultPromptDialog(
    copy: MakeDefaultPromptCopy,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = copy.title) },
        text = { Text(text = copy.body) },
        confirmButton = {
            EnclaveTextButton(
                text = copy.confirmText,
                onClick = onConfirm,
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = copy.dismissText,
                onClick = onDismiss,
            )
        },
    )
}

@Composable
internal fun CouncilSeatDefaultDialog(
    prompt: CouncilSeatDefaultPromptUi,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    MakeDefaultPromptDialog(
        copy =
            MakeDefaultPromptCopy(
                title = stringResource(R.string.council_seat_default_title),
                body =
                    stringResource(
                        R.string.council_seat_default_body,
                        prompt.modelDisplayName,
                        prompt.seatLabel,
                    ),
                confirmText = stringResource(R.string.council_seat_default_yes),
                dismissText = stringResource(R.string.council_seat_default_no),
            ),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun ChatSwapDefaultDialog(
    prompt: ChatSwapDefaultPromptUi,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    MakeDefaultPromptDialog(
        copy =
            MakeDefaultPromptCopy(
                title = stringResource(R.string.chat_swap_default_title),
                body = stringResource(R.string.chat_swap_default_body, prompt.modelDisplayName),
                confirmText = stringResource(R.string.chat_swap_default_yes),
                dismissText = stringResource(R.string.chat_swap_default_no),
            ),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
