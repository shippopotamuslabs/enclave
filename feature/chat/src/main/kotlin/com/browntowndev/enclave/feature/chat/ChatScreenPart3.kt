package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentPickerChrome
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionBottomSheet
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionTab
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.components.CacSessionChooserBottomSheet
import com.browntowndev.enclave.feature.chat.components.LiveVoiceOverlay
import com.browntowndev.enclave.feature.chat.components.ShareBottomSheet

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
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

    if (uiState.isModelOverrideSheetVisible) {
        AssignmentSelectionBottomSheet(
            slotLabel = "Other",
            localAssets = uiState.modelOverrideSheetLocalAssets,
            apiAssets = uiState.modelOverrideSheetApiAssets,
            providedAssets = uiState.modelOverrideSheetProvidedAssets,
            selectedProvidedModelId = uiState.modelOverrideSheetSelectedProvidedModelId,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            initialTab = AssignmentSelectionTab.Provided,
            chrome = AssignmentPickerChrome.Chat,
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
