package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.EngineLoadingIndicator
import com.browntowndev.enclave.feature.chat.components.GeneratingIndicator
import com.browntowndev.enclave.feature.chat.components.ProcessingIndicator
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ThinkingDetailsBottomSheet
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ThinkingDetailsBottomSheetArgs
import com.browntowndev.enclave.feature.chat.components.thinkingindicator.ThinkingIndicator
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/** Reserved height for [GeneratingIndicator] so completion does not collapse layout and shift scroll. */
internal val CrewGeneratingIndicatorReservedHeight = 62.dp

internal sealed interface MessageListIndicatorPlacement {
    val suppressDuplicateThoughtForHeader: Boolean
    val hasTranscriptSegments: Boolean
    val hasRunningActivity: Boolean
    val hasPhaseLiveHeader: Boolean

    data object TopLevel : MessageListIndicatorPlacement {
        override val suppressDuplicateThoughtForHeader: Boolean = false
        override val hasTranscriptSegments: Boolean = false
        override val hasRunningActivity: Boolean = false
        override val hasPhaseLiveHeader: Boolean = false
    }

    data class TranscriptTrailing(
        override val hasRunningActivity: Boolean,
        override val hasPhaseLiveHeader: Boolean,
    ) : MessageListIndicatorPlacement {
        override val suppressDuplicateThoughtForHeader: Boolean = true
        override val hasTranscriptSegments: Boolean = true
    }
}

internal data class MessageListTrailingIndicatorsArgs(
    val message: ChatMessage,
    val hasTranscriptSegments: Boolean,
    val hasRunningActivity: Boolean,
    val hasPhaseLiveHeader: Boolean,
    val chatMode: ChatModeUi,
    val reserveCrewGeneratingSlotState: androidx.compose.runtime.State<Boolean>,
    val isPreview: Boolean,
)

internal fun messageListTrailingIndicators(
    messageListTrailingIndicatorsArgs: MessageListTrailingIndicatorsArgs,
): (@Composable () -> Unit)? {
    return if (messageListTrailingIndicatorsArgs.hasTranscriptSegments) {
        {
            MessageListItemIndicators(
                messageListItemIndicatorsArgs = MessageListItemIndicatorsArgs(
                    modelDisplayName = messageListTrailingIndicatorsArgs.message.modelDisplayName,
                    indicatorState = messageListTrailingIndicatorsArgs.message.indicatorState,
                    transcriptSegments = messageListTrailingIndicatorsArgs.message.transcriptSegments,
                    chatMode = messageListTrailingIndicatorsArgs.chatMode,
                    placement = MessageListIndicatorPlacement.TranscriptTrailing(
                        hasRunningActivity = messageListTrailingIndicatorsArgs.hasRunningActivity,
                        hasPhaseLiveHeader = messageListTrailingIndicatorsArgs.hasPhaseLiveHeader,
                    ),
                    reserveCrewGeneratingSlot = messageListTrailingIndicatorsArgs.reserveCrewGeneratingSlotState.value,
                    isPreview = messageListTrailingIndicatorsArgs.isPreview,
                ),
            )
        }
    } else {
        null
    }
}

internal data class MessageListItemIndicatorsArgs(
    val modelDisplayName: String,
    val indicatorState: IndicatorState?,
    val transcriptSegments: List<TranscriptSegmentUi>,
    val chatMode: ChatModeUi,
    val placement: MessageListIndicatorPlacement,
    val reserveCrewGeneratingSlot: Boolean,
    val isPreview: Boolean,
)

@Composable
internal fun MessageListItemIndicators(
    messageListItemIndicatorsArgs: MessageListItemIndicatorsArgs,
) {
    if (messageListItemIndicatorsArgs.indicatorState == null) return

    var isThinkingSheetVisible by remember { mutableStateOf(value = false) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }

    val startTime = messageListItemIndicatorsArgs.indicatorState?.let(::indicatorThinkingStartTime) ?: 0L
    val isThinkingActive = messageListItemIndicatorsArgs.indicatorState?.let(::isIndicatorThinkingActive) ?: false

    if ((startTime > 0) && isThinkingActive) {
        LaunchedEffect(startTime) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - startTime) / 1000).toInt()
                delay(1.seconds)
            }
        }
    }

    LaunchedEffect(messageListItemIndicatorsArgs.indicatorState) {
        if ((messageListItemIndicatorsArgs.indicatorState != null) && !isThinkingActive) {
            elapsedSeconds = settledIndicatorElapsedSeconds(messageListItemIndicatorsArgs.indicatorState)
        }
    }

    MessageListIndicatorBody(
        messageListIndicatorBodyArgs = MessageListIndicatorBodyArgs(
            modelDisplayName = messageListItemIndicatorsArgs.modelDisplayName,
            indicatorState = messageListItemIndicatorsArgs.indicatorState,
            chatMode = messageListItemIndicatorsArgs.chatMode,
            placement = messageListItemIndicatorsArgs.placement,
            reserveCrewGeneratingSlot = messageListItemIndicatorsArgs.reserveCrewGeneratingSlot,
            elapsedSeconds = elapsedSeconds,
            isThinkingSheetVisible = isThinkingSheetVisible,
        ),
    ) {
        isThinkingSheetVisible = !isThinkingSheetVisible
    }

    if (isThinkingSheetVisible && (messageListItemIndicatorsArgs.indicatorState != null)) {
        ThinkingDetailsBottomSheet(
            args =
                ThinkingDetailsBottomSheetArgs(
                    isVisible = true,
                    thinkingRaw =
                        liveThinkingTextForSheet(
                            messageListItemIndicatorsArgs.transcriptSegments,
                            messageListItemIndicatorsArgs.indicatorState,
                        ),
                    thinkingDurationSeconds = indicatorThinkingDurationForSheet(messageListItemIndicatorsArgs.indicatorState),
                    elapsedSeconds = elapsedSeconds,
                    isStreaming = isIndicatorStreaming(messageListItemIndicatorsArgs.indicatorState),
                    onDismiss = { isThinkingSheetVisible = false },
                ),
            isPreview = messageListItemIndicatorsArgs.isPreview,
        )
    }
}

internal data class MessageListIndicatorBodyArgs(
    val modelDisplayName: String,
    val indicatorState: IndicatorState?,
    val chatMode: ChatModeUi,
    val placement: MessageListIndicatorPlacement,
    val reserveCrewGeneratingSlot: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
)

@Composable
internal fun MessageListIndicatorBody(
    messageListIndicatorBodyArgs: MessageListIndicatorBodyArgs,
    onToggleThinkingSheet: () -> Unit,
) {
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
                    hasRunningActivity = messageListIndicatorBodyArgs.placement.hasRunningActivity,
                    hasPhaseLiveHeader = messageListIndicatorBodyArgs.placement.hasPhaseLiveHeader,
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
                hasRunningActivity = messageListIndicatorBodyArgs.placement.hasRunningActivity,
                hasPhaseLiveHeader = messageListIndicatorBodyArgs.placement.hasPhaseLiveHeader,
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
    val hasRunningActivity: Boolean,
    val hasPhaseLiveHeader: Boolean,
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
                transcriptLayoutShowsTrailingStatusIndicator(
                    thinkingIndicatorSectionArgs.indicatorState,
                    thinkingIndicatorSectionArgs.hasRunningActivity,
                    thinkingIndicatorSectionArgs.hasPhaseLiveHeader,
                )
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
    hasRunningActivity: Boolean,
    hasPhaseLiveHeader: Boolean,
) {
    val showProcessingIndicator =
        when (placement) {
            is MessageListIndicatorPlacement.TopLevel ->
                messageListShowsTopLevelStatusIndicator(indicatorState, hasTranscriptSegments)
            is MessageListIndicatorPlacement.TranscriptTrailing ->
                transcriptLayoutShowsTrailingStatusIndicator(indicatorState, hasRunningActivity, hasPhaseLiveHeader)
        }
    if (showProcessingIndicator) {
        ProcessingIndicator()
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
