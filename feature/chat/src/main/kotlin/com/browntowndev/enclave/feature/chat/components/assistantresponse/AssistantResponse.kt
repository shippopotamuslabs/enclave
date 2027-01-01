package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.TtsPlaybackState
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.DetailBottomSheetConfig
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.DetailBottomSheetController
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.rememberDetailBottomSheetController
import com.browntowndev.enclave.feature.chat.components.toolcalls.ToolCallsBottomSheet

// ENC-1437 (LongParameterList, kept): AssistantResponse public hoisting surface (TTS flags, trailing indicator, message callbacks) called by MessageListItem and previews; internal sub-composables already group theirs.
@Suppress("LongParameterList")
@Composable
fun AssistantResponse(
    modifier: Modifier = Modifier,
    message: ChatMessage,
    isPreview: Boolean = false,
    hasTtsProviderAssigned: Boolean = false,
    isPlayingTts: Boolean = false,
    isLoadingTts: Boolean = false,
    isPausedTts: Boolean = false,
    trailingStatusIndicator: @Composable (() -> Unit)? = null,
    onPlayAudio: (String) -> Unit = {},
    onPauseAudio: () -> Unit = {},
    onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit = { _, _ -> },
    onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit = { _, _, _, _ -> },
    onShareClick: (String) -> Unit = {},
    onStatsClick: (String) -> Unit = {},
    onCouncilSeatClick: ((PipelineStepUi) -> Unit)? = null,
) {
    val contentText = message.content.text
    val pipelineStep = message.content.pipelineStep
    val isStreaming = assistantResponseIsStreaming(message = message, isPreview = isPreview)

    var selectedToolWaveOrdinal by remember(message.id) { mutableStateOf<Int?>(null) }
    var showStepDetails by remember { mutableStateOf(false) }
    var selectedStepName by remember { mutableStateOf("") }
    var showSources by remember { mutableStateOf(false) }
    val detailSheetController = rememberDetailBottomSheetController(usePreviewStub = isPreview)

    AssistantResponseDetailEffects(
        controller = detailSheetController,
        stepDetailsArgs =
            AssistantResponseStepDetailsEffectArgs(
                controller = detailSheetController, showStepDetails = showStepDetails,
                selectedStepName = selectedStepName, contentText = contentText,
                isStreaming = isStreaming, onDismissStep = { showStepDetails = false },
            ),
        showSources = showSources, sources = message.webSearchSources, onDismissSources = { showSources = false },
    )

    Column(modifier = modifier.fillMaxWidth()) {
        val isCompletedStep = pipelineStep != null && pipelineStep != PipelineStepUi.FINAL

        StepResultsRowIfPresent(
            pipelineStep = pipelineStep,
            contentText = contentText,
            indicatorState = message.indicatorState,
            onCouncilSeatClick = onCouncilSeatClick,
            onShowDetails = { stepName ->
                selectedStepName = stepName
                showStepDetails = true
            },
        )

        if (!isCompletedStep) {
            AssistantResponseFinalMessage(
                message = message,
                isPreview = isPreview,
                ttsPlayback =
                    TtsPlaybackState(
                        hasTtsProviderAssigned = hasTtsProviderAssigned,
                        isPlayingTts = isPlayingTts,
                        isLoadingTts = isLoadingTts,
                        isPausedTts = isPausedTts,
                    ),
                trailingStatusIndicator = trailingStatusIndicator,
                callbacks =
                    AssistantResponseCallbacks(
                        onPlayAudio = onPlayAudio,
                        onPauseAudio = onPauseAudio,
                        onArtifactCardClick = onArtifactCardClick,
                        onNavigateToStudio = onNavigateToStudio,
                        onShareClick = onShareClick,
                        onStatsClick = onStatsClick,
                        onShowSources = { showSources = true },
                        onOpenToolCallsSheet = { wave -> selectedToolWaveOrdinal = wave.ordinal },
                    ),
            )
        }
        ToolCallsSheetHost(message.transcriptSegments, selectedToolWaveOrdinal) { selectedToolWaveOrdinal = null }
    }
}

@Composable
private fun StepResultsRowIfPresent(
    pipelineStep: PipelineStepUi?,
    contentText: String,
    indicatorState: IndicatorState?,
    onCouncilSeatClick: ((PipelineStepUi) -> Unit)?,
    onShowDetails: (String) -> Unit,
) {
    when (pipelineStep) {
        null -> Unit
        // Opens the results sheet directly, never the role-assignment model picker.
        PipelineStepUi.FINAL -> {
            if (indicatorState is IndicatorState.Complete && contentText.isNotBlank()) {
                val stepName = PipelineStepUi.FINAL.displayName()
                CompletedStepRow(
                    stepName = stepName,
                    stepOutput = contentText,
                    indicatorState = indicatorState,
                    onClick = { onShowDetails(stepName) },
                )
            }
        }
        else -> {
            val stepName = pipelineStep.displayName()
            CompletedStepRow(
                stepName = stepName,
                stepOutput = contentText,
                indicatorState = indicatorState,
                onClick = completedStepOnClick(pipelineStep, onCouncilSeatClick) {
                    onShowDetails(stepName)
                },
            )
        }
    }
}

private fun completedStepOnClick(
    step: PipelineStepUi,
    onCouncilSeatClick: ((PipelineStepUi) -> Unit)?,
    onShowDetails: () -> Unit,
): () -> Unit =
    if (onCouncilSeatClick != null) {
        { onCouncilSeatClick(step) }
    } else {
        onShowDetails
    }

internal fun assistantResponseIsStreaming(
    message: ChatMessage,
    isPreview: Boolean,
): Boolean =
    message.indicatorState !is IndicatorState.Complete &&
        message.indicatorState !is IndicatorState.None &&
        !isPreview

private data class AssistantResponseStepDetailsEffectArgs(
    val controller: DetailBottomSheetController,
    val showStepDetails: Boolean,
    val selectedStepName: String,
    val contentText: String,
    val isStreaming: Boolean,
    val onDismissStep: () -> Unit,
)

@Composable
private fun AssistantResponseStepDetailsEffect(
    assistantResponseStepDetailsEffectArgs: AssistantResponseStepDetailsEffectArgs,
) {
    SideEffect {
        if (!assistantResponseStepDetailsEffectArgs.showStepDetails) return@SideEffect
        assistantResponseStepDetailsEffectArgs.controller.update(
            DetailBottomSheetConfig.StepCompletion(
                isVisible = true,
                content = assistantResponseStepDetailsEffectArgs.contentText,
                stepName = assistantResponseStepDetailsEffectArgs.selectedStepName,
                isStreaming = assistantResponseStepDetailsEffectArgs.isStreaming,
                onDismiss = assistantResponseStepDetailsEffectArgs.onDismissStep,
            ),
        )
    }
}

@Composable
private fun AssistantResponseSourcesEffect(
    controller: DetailBottomSheetController,
    showSources: Boolean,
    sources: List<com.browntowndev.enclave.feature.chat.WebSearchSourceUi>,
    onDismissSources: () -> Unit,
) {
    SideEffect {
        if (!showSources) return@SideEffect
        controller.update(
            DetailBottomSheetConfig.Sources(
                isVisible = true,
                sources = sources,
                onDismiss = onDismissSources,
            ),
        )
    }
}

/** Live wave lookup by ordinal (ENC-1197 chomp fix): the open sheet tracks
 * the current segment, so RUNNING -> terminal transitions update in place
 * instead of freezing the snapshot captured at tap time. */
internal fun resolveLiveToolWave(
    segments: List<TranscriptSegmentUi>,
    waveOrdinal: Int?,
): TranscriptSegmentUi.ToolCallsRow? =
    waveOrdinal?.let { ordinal ->
        segments.filterIsInstance<TranscriptSegmentUi.ToolCallsRow>().firstOrNull { it.ordinal == ordinal }
    }

@Composable
private fun ToolCallsSheetHost(
    segments: List<TranscriptSegmentUi>,
    waveOrdinal: Int?,
    onDismiss: () -> Unit,
) {
    resolveLiveToolWave(segments, waveOrdinal)?.let { ToolCallsBottomSheet(wave = it, onDismiss = onDismiss) }
}

@Composable
private fun AssistantResponseDetailEffects(
    controller: DetailBottomSheetController,
    stepDetailsArgs: AssistantResponseStepDetailsEffectArgs,
    showSources: Boolean,
    sources: List<com.browntowndev.enclave.feature.chat.WebSearchSourceUi>,
    onDismissSources: () -> Unit,
) {
    AssistantResponseStepDetailsEffect(stepDetailsArgs)
    AssistantResponseSourcesEffect(
        controller = controller,
        showSources = showSources,
        sources = sources,
        onDismissSources = onDismissSources,
    )
}
