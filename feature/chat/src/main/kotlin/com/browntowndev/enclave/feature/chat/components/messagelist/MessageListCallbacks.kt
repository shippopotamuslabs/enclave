package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorAction

@Immutable
internal data class MessageListCallbacks(
    val onCouncilSeatClick: ((com.browntowndev.enclave.feature.chat.PipelineStepUi) -> Unit)? = null,
    val onEditMessage: (String) -> Unit = {},
    val onPlayAudio: (String) -> Unit = {},
    val onPauseAudio: () -> Unit = {},
    val onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit = { _, _ -> },
    val onNavigateToStudio: (
        ids: List<String>,
        uris: List<String>,
        types: List<String>,
        prompts: List<String>,
    ) -> Unit = { _, _, _, _ -> },
    val onShareClick: (String) -> Unit = {},
    val onStatsClick: (String) -> Unit = {},
    val onTurnErrorAction: (Long, ChatTurnErrorAction) -> Unit = { _, _ -> },
    val onTurnErrorDismiss: (Long) -> Unit = {},
)
