package com.browntowndev.enclave.feature.chat.components.assistantresponse

import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi

/** Assistant-response actions (ENC-1437 grouping): audio, artifact, share, and sheet callbacks. */
internal data class AssistantResponseCallbacks(
    val onPlayAudio: (String) -> Unit,
    val onPauseAudio: () -> Unit,
    val onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit,
    val onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    val onShareClick: (String) -> Unit,
    val onStatsClick: (String) -> Unit = {},
    val onShowSources: () -> Unit,
    val onOpenToolCallsSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit,
)
