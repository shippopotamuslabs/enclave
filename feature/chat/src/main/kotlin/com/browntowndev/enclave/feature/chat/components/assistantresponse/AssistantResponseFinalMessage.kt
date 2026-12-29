package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ThinkingDetailsBottomSheet
import com.browntowndev.enclave.feature.chat.components.toolcalls.ToolCallsBottomSheet
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.components.messagelist.liveThinkingTextForSheet

@Suppress("LongParameterList")
@Composable
internal fun AssistantResponseFinalMessage(
    message: ChatMessage,
    contentText: String,
    isStreaming: Boolean,
    isPreview: Boolean,
    hasTtsProviderAssigned: Boolean,
    isPlayingTts: Boolean,
    isLoadingTts: Boolean,
    isPausedTts: Boolean,
    onOpenToolCallsSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit,
    trailingStatusIndicator: @Composable (() -> Unit)?,
    onPlayAudio: (String) -> Unit,
    onPauseAudio: () -> Unit,
    onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit,
    onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    onShareClick: (String) -> Unit,
    onStatsClick: (String) -> Unit = {},
    onShowSources: () -> Unit,
) {
    val openThinkingSheet = rememberTranscriptThinkingSheetOpener(message = message, isPreview = isPreview)

    AssistantResponseTranscript(
        message = message,
        contentText = contentText,
        isStreaming = isStreaming,
        isPreview = isPreview,
        onOpenToolCallsSheet = onOpenToolCallsSheet,
        trailingStatusIndicator = trailingStatusIndicator,
        onOpenThinkingSheet = openThinkingSheet,
    )

    FinalMessageArtifactsSection(
        artifacts = message.content.artifacts,
        messageId = message.id,
        onArtifactCardClick = onArtifactCardClick,
    )

    FinalMessageMediaSection(message = message, onNavigateToStudio = onNavigateToStudio)

    val isComplete = assistantResponseIsComplete(message = message, isPreview = isPreview)

    AssistantResponseActionRow(
        message = message,
        contentText = contentText,
        isComplete = isComplete,
        hasTtsProviderAssigned = hasTtsProviderAssigned,
        isPlayingTts = isPlayingTts,
        isLoadingTts = isLoadingTts,
        isPausedTts = isPausedTts,
        onPlayAudio = onPlayAudio,
        onPauseAudio = onPauseAudio,
        onShareClick = onShareClick,
        onStatsClick = onStatsClick,
        onShowSources = onShowSources,
    )
}

@Composable
private fun rememberTranscriptThinkingSheetOpener(
    message: ChatMessage,
    isPreview: Boolean,
): (String, Long?, Boolean, Int) -> Unit {
    var transcriptSheetVisible by remember { mutableStateOf(false) }
    var transcriptSheetText by remember { mutableStateOf("") }
    var transcriptSheetDurationSeconds by remember { mutableStateOf(0L) }
    var transcriptSheetStreaming by remember { mutableStateOf(false) }
    var transcriptSheetElapsedSeconds by remember { mutableIntStateOf(0) }
    val liveThinkingTextForOpenSheet =
        if (transcriptSheetVisible && transcriptSheetStreaming) {
            liveThinkingTextForSheet(message.transcriptSegments, message.indicatorState)
                .ifBlank { transcriptSheetText }
        } else {
            transcriptSheetText
        }
    if (transcriptSheetVisible) {
        ThinkingDetailsBottomSheet(
            isVisible = transcriptSheetVisible,
            thinkingDurationSeconds = transcriptSheetDurationSeconds,
            thinkingRaw = liveThinkingTextForOpenSheet,
            elapsedSeconds = transcriptSheetElapsedSeconds,
            isStreaming = transcriptSheetStreaming,
            onDismiss = { transcriptSheetVisible = false },
            isPreview = isPreview,
        )
    }
    return { text, durationSeconds, streaming, elapsedForComplete ->
        transcriptSheetText = text
        transcriptSheetDurationSeconds = durationSeconds ?: 0L
        transcriptSheetStreaming = streaming
        transcriptSheetElapsedSeconds = elapsedForComplete
        transcriptSheetVisible = true
    }
}

@Composable
private fun FinalMessageArtifactsSection(
    artifacts: List<ArtifactCardUiModel>,
    messageId: String,
    onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit,
) {
    if (artifacts.isNotEmpty()) {
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        // ENC-1277: square cards span the message column directly under the
        // assistant message that produced each file.
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = ShippopotamusSpacing.s8),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
        ) {
            artifacts.forEach { card ->
                androidx.compose.runtime.key(card.artifactId) {
                    ArtifactCard(
                        card = card,
                        onClick = { onArtifactCardClick(messageId, card) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun FinalMessageMediaSection(
    message: ChatMessage,
    onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
) {
    if (message.content.generatedMediaUris.isNotEmpty()) {
        Spacer(modifier = Modifier.height(16.dp))
        MediaCard(
            uris = message.content.generatedMediaUris,
            mediaTypes = message.content.generatedMediaTypes,
            prompts = message.content.generatedMediaPrompts,
            onClick = { u, t, p -> onNavigateToStudio(message.content.generatedMediaAssetIds, u, t, p) },
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

private fun assistantResponseIsComplete(
    message: ChatMessage,
    isPreview: Boolean,
): Boolean =
    (
        message.indicatorState is IndicatorState.Complete ||
            message.indicatorState is IndicatorState.None ||
            isPreview
    )
