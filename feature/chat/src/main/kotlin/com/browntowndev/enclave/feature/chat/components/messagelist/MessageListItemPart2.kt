package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.components.EngineLoadingIndicator
import com.browntowndev.enclave.feature.chat.components.GeneratingIndicator
import com.browntowndev.enclave.feature.chat.components.ProcessingIndicator
import com.browntowndev.enclave.feature.chat.components.thinkingindicator.ThinkingIndicator

@Composable
internal fun MessageListIndicatorBody(
    messageListIndicatorBodyArgs: MessageListIndicatorBodyArgs,
    onToggleThinkingSheet: () -> Unit,
) {
    if (messageListIndicatorBodyArgs.activeToolCallBanner != null) {
        if (!shouldShowActiveToolCallBanner(messageListIndicatorBodyArgs.placement)) {
            return
        }
        ActiveToolCallIndicator(
            indicatorState = messageListIndicatorBodyArgs.indicatorState,
            activeToolCallBanner = messageListIndicatorBodyArgs.activeToolCallBanner,
            elapsedSeconds = messageListIndicatorBodyArgs.elapsedSeconds,
            isThinkingSheetVisible = messageListIndicatorBodyArgs.isThinkingSheetVisible,
            onToggleThinkingSheet = onToggleThinkingSheet,
        )
        return
    }

    when (messageListIndicatorBodyArgs.indicatorState) {
        is IndicatorState.EngineLoading ->
            EngineLoadingIndicatorSection(
                indicatorState = messageListIndicatorBodyArgs.indicatorState,
                placement = messageListIndicatorBodyArgs.placement,
                hasTranscriptSegments = messageListIndicatorBodyArgs.placement.hasTranscriptSegments,
                modelDisplayName = messageListIndicatorBodyArgs.modelDisplayName,
            )
        is IndicatorState.Thinking ->
            ThinkingIndicatorSection(
                thinkingIndicatorSectionArgs = ThinkingIndicatorSectionArgs(
                    indicatorState = messageListIndicatorBodyArgs.indicatorState,
                    placement = messageListIndicatorBodyArgs.placement,
                    suppressDuplicateThoughtForHeader = messageListIndicatorBodyArgs.placement.suppressDuplicateThoughtForHeader,
                    hasStreamingThinkingSegment = messageListIndicatorBodyArgs.placement.hasStreamingThinkingSegment,
                    elapsedSeconds = messageListIndicatorBodyArgs.elapsedSeconds,
                    isThinkingSheetVisible = messageListIndicatorBodyArgs.isThinkingSheetVisible,
                    onToggleThinkingSheet = onToggleThinkingSheet,
                ),
            )
        is IndicatorState.Processing ->
            ProcessingIndicatorSection(
                indicatorState = messageListIndicatorBodyArgs.indicatorState,
                placement = messageListIndicatorBodyArgs.placement,
                hasTranscriptSegments = messageListIndicatorBodyArgs.placement.hasTranscriptSegments,
                hasStreamingThinkingSegment = messageListIndicatorBodyArgs.placement.hasStreamingThinkingSegment,
            )
        is IndicatorState.Generating, is IndicatorState.Complete -> {
            IndicatorTopLevelSection(
                indicatorState = messageListIndicatorBodyArgs.indicatorState,
                placement = messageListIndicatorBodyArgs.placement,
                chatMode = messageListIndicatorBodyArgs.chatMode,
                reserveCrewGeneratingSlot = messageListIndicatorBodyArgs.reserveCrewGeneratingSlot,
                displayState =
                    ThinkingDisplayState(
                        elapsedSeconds = messageListIndicatorBodyArgs.elapsedSeconds,
                        isThinkingSheetVisible = messageListIndicatorBodyArgs.isThinkingSheetVisible,
                        onToggleThinkingSheet = onToggleThinkingSheet,
                    ),
            )
        }
        is IndicatorState.None, null -> Unit
    }
}

internal fun shouldShowActiveToolCallBanner(placement: MessageListIndicatorPlacement): Boolean =
    !((placement is MessageListIndicatorPlacement.TranscriptTrailing) &&
        !showsTrailingActiveToolCall(placement.hasStreamingThinkingSegment))

internal data class ThinkingDisplayState(
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
internal fun IndicatorTopLevelSection(
    indicatorState: IndicatorState,
    placement: MessageListIndicatorPlacement,
    chatMode: ChatModeUi,
    reserveCrewGeneratingSlot: Boolean,
    displayState: ThinkingDisplayState,
) {
    if (placement != MessageListIndicatorPlacement.TopLevel) return
    when (indicatorState) {
        is IndicatorState.Generating ->
            GeneratingIndicatorSection(
                generatingIndicatorSectionArgs = GeneratingIndicatorSectionArgs(
                    indicatorState = indicatorState,
                    chatMode = chatMode,
                    suppressDuplicateThoughtForHeader = placement.suppressDuplicateThoughtForHeader,
                    elapsedSeconds = displayState.elapsedSeconds,
                    isThinkingSheetVisible = displayState.isThinkingSheetVisible,
                    onToggleThinkingSheet = displayState.onToggleThinkingSheet,
                ),
            )
        is IndicatorState.Complete ->
            CompleteIndicatorSection(
                completeIndicatorSectionArgs = CompleteIndicatorSectionArgs(
                    indicatorState = indicatorState,
                    suppressDuplicateThoughtForHeader = placement.suppressDuplicateThoughtForHeader,
                    reserveCrewGeneratingSlot = reserveCrewGeneratingSlot,
                    elapsedSeconds = displayState.elapsedSeconds,
                    isThinkingSheetVisible = displayState.isThinkingSheetVisible,
                    onToggleThinkingSheet = displayState.onToggleThinkingSheet,
                ),
            )
        else -> Unit
    }
}

@Composable
internal fun EngineLoadingIndicatorSection(
    indicatorState: IndicatorState.EngineLoading,
    placement: MessageListIndicatorPlacement,
    hasTranscriptSegments: Boolean,
    modelDisplayName: String,
) {
    if (
        (placement == MessageListIndicatorPlacement.TopLevel) &&
        messageListShowsTopLevelStatusIndicator(indicatorState, hasTranscriptSegments)
    ) {
        EngineLoadingIndicator(modelDisplayName = modelDisplayName)
    }
}

internal data class ThinkingIndicatorSectionArgs(
    val indicatorState: IndicatorState.Thinking,
    val placement: MessageListIndicatorPlacement,
    val suppressDuplicateThoughtForHeader: Boolean,
    val hasStreamingThinkingSegment: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
internal fun ThinkingIndicatorSection(
    thinkingIndicatorSectionArgs: ThinkingIndicatorSectionArgs,
) {
    val showThinkingIndicator =
        when (thinkingIndicatorSectionArgs.placement) {
            is MessageListIndicatorPlacement.TopLevel ->
                transcriptLayoutShowsTopThinkingIndicator(thinkingIndicatorSectionArgs.indicatorState, thinkingIndicatorSectionArgs
                    .suppressDuplicateThoughtForHeader)
            is MessageListIndicatorPlacement.TranscriptTrailing ->
                transcriptLayoutShowsTrailingStatusIndicator(thinkingIndicatorSectionArgs.indicatorState, thinkingIndicatorSectionArgs
                    .hasStreamingThinkingSegment)
        }
    if (showThinkingIndicator) {
        ThinkingIndicator(
            elapsedSeconds = thinkingIndicatorSectionArgs.elapsedSeconds,
            isExpanded = thinkingIndicatorSectionArgs.isThinkingSheetVisible,
            onToggleDetails = thinkingIndicatorSectionArgs.onToggleThinkingSheet,
        )
    }
}

@Composable
internal fun ProcessingIndicatorSection(
    indicatorState: IndicatorState.Processing,
    placement: MessageListIndicatorPlacement,
    hasTranscriptSegments: Boolean,
    hasStreamingThinkingSegment: Boolean,
) {
    val showProcessingIndicator =
        when (placement) {
            is MessageListIndicatorPlacement.TopLevel ->
                messageListShowsTopLevelStatusIndicator(indicatorState, hasTranscriptSegments)
            is MessageListIndicatorPlacement.TranscriptTrailing ->
                transcriptLayoutShowsTrailingStatusIndicator(indicatorState, hasStreamingThinkingSegment)
        }
    if (showProcessingIndicator) {
        ProcessingIndicator()
    }
}

@Composable
internal fun ActiveToolCallIndicator(
    indicatorState: IndicatorState?,
    activeToolCallBanner: ToolCallBannerUi,
    elapsedSeconds: Int,
    isThinkingSheetVisible: Boolean,
    onToggleThinkingSheet: () -> Unit,
) {
    if (indicatorState is IndicatorState.Thinking) {
        ThinkingIndicator(
            elapsedSeconds = elapsedSeconds,
            isExpanded = isThinkingSheetVisible,
            toolCallBanner = activeToolCallBanner,
            onToggleDetails = onToggleThinkingSheet,
        )
    } else {
        ProcessingIndicator(toolCallBanner = activeToolCallBanner)
    }
}

internal data class GeneratingIndicatorSectionArgs(
    val indicatorState: IndicatorState.Generating,
    val chatMode: ChatModeUi,
    val suppressDuplicateThoughtForHeader: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
internal fun GeneratingIndicatorSection(
    generatingIndicatorSectionArgs: GeneratingIndicatorSectionArgs,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (transcriptLayoutShowsAggregateThoughtForHeader(generatingIndicatorSectionArgs.indicatorState, generatingIndicatorSectionArgs
            .suppressDuplicateThoughtForHeader)) {
            ThoughtForHeader(
                modifier = Modifier.padding(top = 8.dp),
                durationText = formatThinkingDuration(generatingIndicatorSectionArgs.elapsedSeconds),
                isExpanded = generatingIndicatorSectionArgs.isThinkingSheetVisible,
                onViewFullThinking = generatingIndicatorSectionArgs.onToggleThinkingSheet,
            )
        }

        if (generatingIndicatorSectionArgs.chatMode == ChatModeUi.COUNCIL) {
            GeneratingIndicator()
        }
    }
}

internal data class CompleteIndicatorSectionArgs(
    val indicatorState: IndicatorState.Complete,
    val suppressDuplicateThoughtForHeader: Boolean,
    val reserveCrewGeneratingSlot: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
internal fun CompleteIndicatorSection(
    completeIndicatorSectionArgs: CompleteIndicatorSectionArgs,
) {
    if (transcriptLayoutShowsAggregateThoughtForHeader(completeIndicatorSectionArgs.indicatorState, completeIndicatorSectionArgs
        .suppressDuplicateThoughtForHeader)) {
        ThoughtForHeader(
            modifier = Modifier.padding(top = 8.dp),
            durationText = formatThinkingDuration(completeIndicatorSectionArgs.elapsedSeconds),
            isExpanded = completeIndicatorSectionArgs.isThinkingSheetVisible,
            onViewFullThinking = completeIndicatorSectionArgs.onToggleThinkingSheet,
        )
    }
    if (completeIndicatorSectionArgs.reserveCrewGeneratingSlot) {
        Spacer(modifier = Modifier.height(CrewGeneratingIndicatorReservedHeight))
    }
}
