package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi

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
    val onPlayAudioRef = rememberUpdatedState(callbacks.onPlayAudio)
    val onPauseAudioRef = rememberUpdatedState(callbacks.onPauseAudio)
    val onArtifactCardClickRef = rememberUpdatedState(callbacks.onArtifactCardClick)
    val onNavigateToStudioRef = rememberUpdatedState(callbacks.onNavigateToStudio)
    val onShareClickRef = rememberUpdatedState(callbacks.onShareClick)
    val onStatsClickRef = rememberUpdatedState(callbacks.onStatsClick)
    // Keyed on state: the callbacks write to this state's MutableStates, so
    // a slot reused for another message must not keep the first state's.
    return remember(state) {
        AssistantResponseCallbacks(
            onPlayAudio = { onPlayAudioRef.value(it) },
            onPauseAudio = { onPauseAudioRef.value() },
            onArtifactCardClick = { messageId, card -> onArtifactCardClickRef.value(messageId, card) },
            onNavigateToStudio = { ids, uris, types, prompts ->
                onNavigateToStudioRef.value(ids, uris, types, prompts)
            },
            onShareClick = { onShareClickRef.value(it) },
            onStatsClick = { onStatsClickRef.value(it) },
            onShowSources = state.onShowSources,
            onOpenToolCallsSheet = state.onOpenToolCallsSheet,
        )
    }
}

