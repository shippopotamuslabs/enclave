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
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.DetailBottomSheetConfig
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.DetailBottomSheetController
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.rememberDetailBottomSheetController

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
    toolCallBanner: ToolCallBannerUi? = null,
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

    var showStepDetails by remember { mutableStateOf(false) }
    var selectedStepName by remember { mutableStateOf("") }
    var showSources by remember { mutableStateOf(false) }
    val detailSheetController = rememberDetailBottomSheetController(usePreviewStub = isPreview)

    AssistantResponseStepDetailsEffect(
        assistantResponseStepDetailsEffectArgs = AssistantResponseStepDetailsEffectArgs(
            controller = detailSheetController,
            showStepDetails = showStepDetails,
            selectedStepName = selectedStepName,
            contentText = contentText,
            isStreaming = isStreaming,
            onDismissStep = { showStepDetails = false },
        ),
    )
    AssistantResponseSourcesEffect(
        controller = detailSheetController,
        showSources = showSources,
        sources = message.webSearchSources,
        onDismissSources = { showSources = false },
    )

    Column(modifier = modifier.fillMaxWidth()) {
        val isCompletedStep = pipelineStep != null && pipelineStep != PipelineStepUi.FINAL

        FinalSeatRowIfPresent(pipelineStep, contentText, message.indicatorState) { stepName ->
            selectedStepName = stepName
            showStepDetails = true
        }
        CompletedStepRowIfPresent(pipelineStep, contentText, message.indicatorState, onCouncilSeatClick) { stepName ->
            selectedStepName = stepName
            showStepDetails = true
        }

        if (!isCompletedStep) {
            AssistantResponseFinalMessage(
                message = message,
                contentText = contentText,
                isStreaming = isStreaming,
                isPreview = isPreview,
                hasTtsProviderAssigned = hasTtsProviderAssigned,
                isPlayingTts = isPlayingTts,
                isLoadingTts = isLoadingTts,
                isPausedTts = isPausedTts,
                toolCallBanner = toolCallBanner,
                trailingStatusIndicator = trailingStatusIndicator,
                onPlayAudio = onPlayAudio,
                onPauseAudio = onPauseAudio,
                onArtifactCardClick = onArtifactCardClick,
                onNavigateToStudio = onNavigateToStudio,
                onShareClick = onShareClick,
                onStatsClick = onStatsClick,
                onShowSources = { showSources = true },
            )
        }
    }
}

/**
 * Renders the Final Review results row only when a completed council review
 * produced output; tapping it always opens the review results sheet, never
 * the role-assignment model picker.
 */
@Composable
private fun FinalSeatRowIfPresent(
    pipelineStep: PipelineStepUi?,
    contentText: String,
    indicatorState: IndicatorState?,
    onShowDetails: (String) -> Unit,
) {
    if (
        pipelineStep == PipelineStepUi.FINAL &&
        indicatorState is IndicatorState.Complete &&
        contentText.isNotBlank()
    ) {
        val stepName = PipelineStepUi.FINAL.displayName()
        CompletedStepRow(
            stepName = stepName,
            stepOutput = contentText,
            indicatorState = indicatorState,
            onClick = { onShowDetails(stepName) },
        )
    }
}

@Composable
private fun CompletedStepRowIfPresent(
    pipelineStep: PipelineStepUi?,
    contentText: String,
    indicatorState: IndicatorState?,
    onCouncilSeatClick: ((PipelineStepUi) -> Unit)?,
    onShowDetails: (String) -> Unit,
) {
    if (pipelineStep != null && pipelineStep != PipelineStepUi.FINAL) {
        CompletedStepRow(
            stepName = pipelineStep.displayName(),
            stepOutput = contentText,
            indicatorState = indicatorState,
            onClick = completedStepOnClick(pipelineStep, onCouncilSeatClick) {
                onShowDetails(pipelineStep.displayName())
            },
        )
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

private fun assistantResponseIsStreaming(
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
