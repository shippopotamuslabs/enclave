package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.EngineLoadingIndicator
import com.browntowndev.enclave.feature.chat.components.GeneratingIndicator
import com.browntowndev.enclave.feature.chat.components.ProcessingIndicator
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponse
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ThinkingDetailsBottomSheet
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble
import com.browntowndev.enclave.feature.chat.components.thinkingindicator.ThinkingIndicator
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/** Reserved height for [GeneratingIndicator] so completion does not collapse layout and shift scroll. */
private val CrewGeneratingIndicatorReservedHeight = 62.dp

private sealed interface MessageListIndicatorPlacement {
    val suppressDuplicateThoughtForHeader: Boolean
    val hasTranscriptSegments: Boolean
    val hasStreamingThinkingSegment: Boolean

    data object TopLevel : MessageListIndicatorPlacement {
        override val suppressDuplicateThoughtForHeader: Boolean = false
        override val hasTranscriptSegments: Boolean = false
        override val hasStreamingThinkingSegment: Boolean = false
    }

    data class TranscriptTrailing(
        override val hasStreamingThinkingSegment: Boolean,
    ) : MessageListIndicatorPlacement {
        override val suppressDuplicateThoughtForHeader: Boolean = true
        override val hasTranscriptSegments: Boolean = true
    }
}

@Composable
internal fun MessageListItem(
    message: ChatMessage,
    activeToolCallBanner: ToolCallBannerUi?,
    hasTtsProviderAssigned: Boolean,
    isPlayingTts: Boolean,
    isLoadingTts: Boolean,
    isPausedTts: Boolean,
    chatMode: ChatModeUi,
    callbacks: MessageListCallbacks,
    isPreview: Boolean,
    modifier: Modifier = Modifier,
) {
    val reserveCrewGeneratingSlotState = rememberReserveCrewGeneratingSlot(chatMode = chatMode, message = message)
    var reserveCrewGeneratingSlot by reserveCrewGeneratingSlotState

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
    ) {
        val (hasTranscriptSegments, hasStreamingThinkingSegment) = messageListTranscriptFlags(message)
        if (!hasTranscriptSegments) {
            MessageListItemIndicators(
                modelDisplayName = message.modelDisplayName,
                indicatorState = message.indicatorState,
                transcriptSegments = message.transcriptSegments,
                activeToolCallBanner = activeToolCallBanner,
                chatMode = chatMode,
                placement = MessageListIndicatorPlacement.TopLevel,
                reserveCrewGeneratingSlot = reserveCrewGeneratingSlot,
                isPreview = isPreview,
            )
        }

        if (message.role == MessageRole.User) {
            MessageBubble(
                message = message,
                onEditClick = callbacks.onEditMessage,
            )
        } else {
            AssistantResponse(
                message = message,
                isPreview = isPreview,
                hasTtsProviderAssigned = hasTtsProviderAssigned,
                isPlayingTts = isPlayingTts,
                isLoadingTts = isLoadingTts,
                isPausedTts = isPausedTts,
                toolCallBanner = activeToolCallBanner,
                trailingStatusIndicator =
                    messageListTrailingIndicators(
                        message = message,
                        hasTranscriptSegments = hasTranscriptSegments,
                        hasStreamingThinkingSegment = hasStreamingThinkingSegment,
                        activeToolCallBanner = activeToolCallBanner,
                        chatMode = chatMode,
                        reserveCrewGeneratingSlotState = reserveCrewGeneratingSlotState,
                        isPreview = isPreview,
                    ),
                onPlayAudio = callbacks.onPlayAudio,
                onPauseAudio = callbacks.onPauseAudio,
                onArtifactCardClick = callbacks.onArtifactCardClick,
                onNavigateToStudio = callbacks.onNavigateToStudio,
                onShareClick = callbacks.onShareClick,
                onStatsClick = callbacks.onStatsClick,
            )
        }
    }
}

@Composable
private fun rememberReserveCrewGeneratingSlot(
    chatMode: ChatModeUi,
    message: ChatMessage,
): androidx.compose.runtime.MutableState<Boolean> {
    val state = remember(message.id) { mutableStateOf(value = false) }
    // Synchronous one-way latch: SideEffect, not LaunchedEffect (ENC-1108).
    // The block never suspends, and re-running it on every composition is
    // harmless because the write is idempotent and never reverses.
    SideEffect {
        if ((chatMode == ChatModeUi.COUNCIL) && (message.indicatorState is IndicatorState.Generating)) {
            state.value = true
        }
    }
    return state
}

private fun messageListTranscriptFlags(message: ChatMessage): Pair<Boolean, Boolean> {
    val hasTranscriptSegments = message.transcriptSegments.isNotEmpty()
    val hasStreamingThinkingSegment =
        message.transcriptSegments.any { segment ->
            (segment is TranscriptSegmentUi.ThinkingBlock) && segment.isStreaming
        }
    return hasTranscriptSegments to hasStreamingThinkingSegment
}

private fun messageListTrailingIndicators(
    message: ChatMessage,
    hasTranscriptSegments: Boolean,
    hasStreamingThinkingSegment: Boolean,
    activeToolCallBanner: ToolCallBannerUi?,
    chatMode: ChatModeUi,
    reserveCrewGeneratingSlotState: androidx.compose.runtime.State<Boolean>,
    isPreview: Boolean,
): (@Composable () -> Unit)? =
    if (hasTranscriptSegments) {
        {
            MessageListItemIndicators(
                modelDisplayName = message.modelDisplayName,
                indicatorState = message.indicatorState,
                transcriptSegments = message.transcriptSegments,
                activeToolCallBanner = activeToolCallBanner,
                chatMode = chatMode,
                placement =
                    MessageListIndicatorPlacement.TranscriptTrailing(
                        hasStreamingThinkingSegment = hasStreamingThinkingSegment,
                    ),
                reserveCrewGeneratingSlot = reserveCrewGeneratingSlotState.value,
                isPreview = isPreview,
            )
        }
    } else {
        null
    }

@Composable
private fun MessageListItemIndicators(
    modelDisplayName: String,
    indicatorState: IndicatorState?,
    transcriptSegments: List<TranscriptSegmentUi>,
    activeToolCallBanner: ToolCallBannerUi?,
    chatMode: ChatModeUi,
    placement: MessageListIndicatorPlacement,
    reserveCrewGeneratingSlot: Boolean,
    isPreview: Boolean,
) {
    if ((indicatorState == null) && (activeToolCallBanner == null)) return

    var isThinkingSheetVisible by remember { mutableStateOf(value = false) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }

    val startTime = indicatorState?.let(::indicatorThinkingStartTime) ?: 0L
    val isThinkingActive = indicatorState?.let(::isIndicatorThinkingActive) ?: false

    if ((startTime > 0) && isThinkingActive) {
        LaunchedEffect(startTime) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - startTime) / 1000).toInt()
                delay(1.seconds)
            }
        }
    }

    LaunchedEffect(indicatorState) {
        if ((indicatorState != null) && !isThinkingActive) {
            elapsedSeconds = settledIndicatorElapsedSeconds(indicatorState)
        }
    }

    MessageListIndicatorBody(
        modelDisplayName = modelDisplayName,
        indicatorState = indicatorState,
        activeToolCallBanner = activeToolCallBanner,
        chatMode = chatMode,
        placement = placement,
        reserveCrewGeneratingSlot = reserveCrewGeneratingSlot,
        elapsedSeconds = elapsedSeconds,
        isThinkingSheetVisible = isThinkingSheetVisible,
    ) {
        isThinkingSheetVisible = !isThinkingSheetVisible
    }

    if (isThinkingSheetVisible && (indicatorState != null)) {
        ThinkingDetailsBottomSheet(
            isVisible = true,
            thinkingRaw = liveThinkingTextForSheet(transcriptSegments, indicatorState),
            thinkingDurationSeconds = indicatorThinkingDurationForSheet(indicatorState),
            elapsedSeconds = elapsedSeconds,
            isStreaming = isIndicatorStreaming(indicatorState),
            onDismiss = { isThinkingSheetVisible = false },
            isPreview = isPreview,
        )
    }
}

@Composable
private fun MessageListIndicatorBody(
    modelDisplayName: String,
    indicatorState: IndicatorState?,
    activeToolCallBanner: ToolCallBannerUi?,
    chatMode: ChatModeUi,
    placement: MessageListIndicatorPlacement,
    reserveCrewGeneratingSlot: Boolean,
    elapsedSeconds: Int,
    isThinkingSheetVisible: Boolean,
    onToggleThinkingSheet: () -> Unit,
) {
    if (activeToolCallBanner != null) {
        if (!shouldShowActiveToolCallBanner(placement)) {
            return
        }
        ActiveToolCallIndicator(
            indicatorState = indicatorState,
            activeToolCallBanner = activeToolCallBanner,
            elapsedSeconds = elapsedSeconds,
            isThinkingSheetVisible = isThinkingSheetVisible,
            onToggleThinkingSheet = onToggleThinkingSheet,
        )
        return
    }

    when (indicatorState) {
        is IndicatorState.EngineLoading ->
            EngineLoadingIndicatorSection(
                indicatorState = indicatorState,
                placement = placement,
                hasTranscriptSegments = placement.hasTranscriptSegments,
                modelDisplayName = modelDisplayName,
            )
        is IndicatorState.Thinking ->
            ThinkingIndicatorSection(
                indicatorState = indicatorState,
                placement = placement,
                suppressDuplicateThoughtForHeader = placement.suppressDuplicateThoughtForHeader,
                hasStreamingThinkingSegment = placement.hasStreamingThinkingSegment,
                elapsedSeconds = elapsedSeconds,
                isThinkingSheetVisible = isThinkingSheetVisible,
                onToggleThinkingSheet = onToggleThinkingSheet,
            )
        is IndicatorState.Processing ->
            ProcessingIndicatorSection(
                indicatorState = indicatorState,
                placement = placement,
                hasTranscriptSegments = placement.hasTranscriptSegments,
                hasStreamingThinkingSegment = placement.hasStreamingThinkingSegment,
            )
        is IndicatorState.Generating, is IndicatorState.Complete -> {
            IndicatorTopLevelSection(
                indicatorState = indicatorState,
                placement = placement,
                chatMode = chatMode,
                reserveCrewGeneratingSlot = reserveCrewGeneratingSlot,
                displayState =
                    ThinkingDisplayState(
                        elapsedSeconds = elapsedSeconds,
                        isThinkingSheetVisible = isThinkingSheetVisible,
                        onToggleThinkingSheet = onToggleThinkingSheet,
                    ),
            )
        }
        is IndicatorState.None, null -> Unit
    }
}

private fun shouldShowActiveToolCallBanner(placement: MessageListIndicatorPlacement): Boolean =
    !((placement is MessageListIndicatorPlacement.TranscriptTrailing) &&
        !showsTrailingActiveToolCall(placement.hasStreamingThinkingSegment))

private data class ThinkingDisplayState(
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
private fun IndicatorTopLevelSection(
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
                indicatorState = indicatorState,
                chatMode = chatMode,
                suppressDuplicateThoughtForHeader = placement.suppressDuplicateThoughtForHeader,
                elapsedSeconds = displayState.elapsedSeconds,
                isThinkingSheetVisible = displayState.isThinkingSheetVisible,
                onToggleThinkingSheet = displayState.onToggleThinkingSheet,
            )
        is IndicatorState.Complete ->
            CompleteIndicatorSection(
                indicatorState = indicatorState,
                suppressDuplicateThoughtForHeader = placement.suppressDuplicateThoughtForHeader,
                reserveCrewGeneratingSlot = reserveCrewGeneratingSlot,
                elapsedSeconds = displayState.elapsedSeconds,
                isThinkingSheetVisible = displayState.isThinkingSheetVisible,
                onToggleThinkingSheet = displayState.onToggleThinkingSheet,
            )
        else -> Unit
    }
}

@Composable
private fun EngineLoadingIndicatorSection(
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

@Composable
private fun ThinkingIndicatorSection(
    indicatorState: IndicatorState.Thinking,
    placement: MessageListIndicatorPlacement,
    suppressDuplicateThoughtForHeader: Boolean,
    hasStreamingThinkingSegment: Boolean,
    elapsedSeconds: Int,
    isThinkingSheetVisible: Boolean,
    onToggleThinkingSheet: () -> Unit,
) {
    val showThinkingIndicator =
        when (placement) {
            is MessageListIndicatorPlacement.TopLevel ->
                transcriptLayoutShowsTopThinkingIndicator(indicatorState, suppressDuplicateThoughtForHeader)
            is MessageListIndicatorPlacement.TranscriptTrailing ->
                transcriptLayoutShowsTrailingStatusIndicator(indicatorState, hasStreamingThinkingSegment)
        }
    if (showThinkingIndicator) {
        ThinkingIndicator(
            elapsedSeconds = elapsedSeconds,
            isExpanded = isThinkingSheetVisible,
            onToggleDetails = onToggleThinkingSheet,
        )
    }
}

@Composable
private fun ProcessingIndicatorSection(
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
private fun ActiveToolCallIndicator(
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

@Composable
private fun GeneratingIndicatorSection(
    indicatorState: IndicatorState.Generating,
    chatMode: ChatModeUi,
    suppressDuplicateThoughtForHeader: Boolean,
    elapsedSeconds: Int,
    isThinkingSheetVisible: Boolean,
    onToggleThinkingSheet: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (transcriptLayoutShowsAggregateThoughtForHeader(indicatorState, suppressDuplicateThoughtForHeader)) {
            ThoughtForHeader(
                modifier = Modifier.padding(top = 8.dp),
                durationText = formatThinkingDuration(elapsedSeconds),
                isExpanded = isThinkingSheetVisible,
                onViewFullThinking = onToggleThinkingSheet,
            )
        }

        if (chatMode == ChatModeUi.COUNCIL) {
            GeneratingIndicator()
        }
    }
}

@Composable
private fun CompleteIndicatorSection(
    indicatorState: IndicatorState.Complete,
    suppressDuplicateThoughtForHeader: Boolean,
    reserveCrewGeneratingSlot: Boolean,
    elapsedSeconds: Int,
    isThinkingSheetVisible: Boolean,
    onToggleThinkingSheet: () -> Unit,
) {
    if (transcriptLayoutShowsAggregateThoughtForHeader(indicatorState, suppressDuplicateThoughtForHeader)) {
        ThoughtForHeader(
            modifier = Modifier.padding(top = 8.dp),
            durationText = formatThinkingDuration(elapsedSeconds),
            isExpanded = isThinkingSheetVisible,
            onViewFullThinking = onToggleThinkingSheet,
        )
    }
    if (reserveCrewGeneratingSlot) {
        Spacer(modifier = Modifier.height(CrewGeneratingIndicatorReservedHeight))
    }
}
