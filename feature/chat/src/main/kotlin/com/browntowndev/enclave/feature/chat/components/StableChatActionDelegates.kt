package com.browntowndev.enclave.feature.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel

/**
 * Stable delegating lambdas for the message actions both the message list
 * and the assistant response expose. Each lambda reads the latest callback
 * through its [State] ref, so one instance stays valid across recompositions
 * that pass fresh lambdas.
 */
internal class StableChatActionDelegates(
    onPlayAudioRef: State<(String) -> Unit>,
    onPauseAudioRef: State<() -> Unit>,
    onArtifactCardClickRef: State<(String, ArtifactCardUiModel) -> Unit>,
    onNavigateToStudioRef: State<(List<String>, List<String>, List<String>, List<String>) -> Unit>,
    onShareClickRef: State<(String) -> Unit>,
    onStatsClickRef: State<(String) -> Unit>,
) {
    val onPlayAudio: (String) -> Unit = { onPlayAudioRef.value(it) }
    val onPauseAudio: () -> Unit = { onPauseAudioRef.value() }
    val onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit =
        { messageId, card -> onArtifactCardClickRef.value(messageId, card) }
    val onNavigateToStudio: (List<String>, List<String>, List<String>, List<String>) -> Unit =
        { ids, uris, types, prompts -> onNavigateToStudioRef.value(ids, uris, types, prompts) }
    val onShareClick: (String) -> Unit = { onShareClickRef.value(it) }
    val onStatsClick: (String) -> Unit = { onStatsClickRef.value(it) }
}

/** Raw message action callbacks that [StableChatActionDelegates] wraps. */
internal data class ChatActionCallbacks(
    val onPlayAudio: (String) -> Unit,
    val onPauseAudio: () -> Unit,
    val onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit,
    val onNavigateToStudio: (List<String>, List<String>, List<String>, List<String>) -> Unit,
    val onShareClick: (String) -> Unit,
    val onStatsClick: (String) -> Unit,
)

@Composable
internal fun rememberStableChatActionDelegates(
    callbacks: ChatActionCallbacks,
): StableChatActionDelegates {
    val onPlayAudioRef = rememberUpdatedState(callbacks.onPlayAudio)
    val onPauseAudioRef = rememberUpdatedState(callbacks.onPauseAudio)
    val onArtifactCardClickRef = rememberUpdatedState(callbacks.onArtifactCardClick)
    val onNavigateToStudioRef = rememberUpdatedState(callbacks.onNavigateToStudio)
    val onShareClickRef = rememberUpdatedState(callbacks.onShareClick)
    val onStatsClickRef = rememberUpdatedState(callbacks.onStatsClick)
    return remember {
        StableChatActionDelegates(
            onPlayAudioRef = onPlayAudioRef,
            onPauseAudioRef = onPauseAudioRef,
            onArtifactCardClickRef = onArtifactCardClickRef,
            onNavigateToStudioRef = onNavigateToStudioRef,
            onShareClickRef = onShareClickRef,
            onStatsClickRef = onStatsClickRef,
        )
    }
}
