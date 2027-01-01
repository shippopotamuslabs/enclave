package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.ChatActionCallbacks
import com.browntowndev.enclave.feature.chat.components.rememberStableChatActionDelegates

/** Local sheet/selection state holders plus their stable actions. */
internal class AssistantResponseLocalState(
    val selectedToolWaveOrdinal: MutableState<Int?>,
    val showStepDetails: MutableState<Boolean>,
    val selectedStepName: MutableState<String>,
    val showSources: MutableState<Boolean>,
) {
    val onShowDetails: (String) -> Unit = { stepName ->
        selectedStepName.value = stepName
        showStepDetails.value = true
    }
    val onDismissStep: () -> Unit = { showStepDetails.value = false }
    val onDismissSources: () -> Unit = { showSources.value = false }
    val onDismissToolCalls: () -> Unit = { selectedToolWaveOrdinal.value = null }
    val onShowSources: () -> Unit = { showSources.value = true }
    val onOpenToolCallsSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit = { wave ->
        selectedToolWaveOrdinal.value = wave.ordinal
    }
}

@Composable
internal fun rememberAssistantResponseLocalState(messageId: String): AssistantResponseLocalState =
    remember(messageId) {
        AssistantResponseLocalState(
            selectedToolWaveOrdinal = mutableStateOf(null),
            showStepDetails = mutableStateOf(false),
            selectedStepName = mutableStateOf(""),
            showSources = mutableStateOf(false),
        )
    }

// Built once from latest-value refs, so the callbacks stay equal across
// recompositions even when the caller passes fresh lambdas.
@Composable
internal fun rememberStableAssistantResponseCallbacks(
    state: AssistantResponseLocalState,
    callbacks: AssistantResponseCallbacks,
): AssistantResponseCallbacks {
    val delegates =
        rememberStableChatActionDelegates(
            ChatActionCallbacks(
                onPlayAudio = callbacks.onPlayAudio,
                onPauseAudio = callbacks.onPauseAudio,
                onArtifactCardClick = callbacks.onArtifactCardClick,
                onNavigateToStudio = callbacks.onNavigateToStudio,
                onShareClick = callbacks.onShareClick,
                onStatsClick = callbacks.onStatsClick,
            ),
        )
    // Keyed on state: the sheet callbacks write to this state's
    // MutableStates, so a slot reused for another message must not keep
    // the first state's. The action delegates read latest-value refs and
    // stay valid across that swap.
    return remember(state, delegates) {
        AssistantResponseCallbacks(
            onPlayAudio = delegates.onPlayAudio,
            onPauseAudio = delegates.onPauseAudio,
            onArtifactCardClick = delegates.onArtifactCardClick,
            onNavigateToStudio = delegates.onNavigateToStudio,
            onShareClick = delegates.onShareClick,
            onStatsClick = delegates.onStatsClick,
            onShowSources = state.onShowSources,
            onOpenToolCallsSheet = state.onOpenToolCallsSheet,
        )
    }
}

