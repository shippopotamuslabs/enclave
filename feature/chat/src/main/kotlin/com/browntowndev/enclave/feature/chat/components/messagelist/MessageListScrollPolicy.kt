package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.feature.chat.mapping.OPTIMISTIC_PENDING_CHAT_ID
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val MESSAGE_LIST_HEIGHT_COMMIT_MIN_DELTA_PX = 8

internal fun shouldCommitMessageHeightPx(
    previousHeightPx: Int?,
    newHeightPx: Int,
    minDeltaPx: Int = MESSAGE_LIST_HEIGHT_COMMIT_MIN_DELTA_PX,
): Boolean {
    if (previousHeightPx == null) return true
    return abs(newHeightPx - previousHeightPx) >= minDeltaPx
}

internal fun activeInteractionMinHeight(
    viewportHeight: Dp,
    verticalContentPadding: Dp,
): Dp = maxOf(0.dp, viewportHeight - verticalContentPadding)

internal sealed interface MessageListProgrammaticScrollAction {
    data object None : MessageListProgrammaticScrollAction

    data class ScrollToUserTurn(
        val lazyIndex: Int,
        val animated: Boolean,
    ) : MessageListProgrammaticScrollAction
}

internal fun messageListScrollTargetLazyIndex(
    messageCount: Int,
    latestUserMessageIndex: Int,
): Int {
    if (messageCount <= 0) return 0
    return if (latestUserMessageIndex != -1) {
        latestUserMessageIndex
    } else {
        messageCount - 1
    }
}

/**
 * Last lazy index when [queuedSteerCount] queued-steer items render after
 * [messageCount] message items (ENC-1355). Shared by the programmatic
 * scroll resolver and the scroll-to-bottom FAB target so both name the
 * same bottom item.
 */
internal fun messageListLastLazyIndex(
    messageCount: Int,
    queuedSteerCount: Int,
): Int = (messageCount + queuedSteerCount - 1).coerceAtLeast(0)

internal fun messageListActiveTurnContentHeightPx(
    itemHeightsPx: List<Int>,
    itemSpacingPx: Float,
): Int {
    if (itemHeightsPx.isEmpty()) return 0
    val spacingPx = itemSpacingPx * (itemHeightsPx.size - 1)
    return (itemHeightsPx.sum() + spacingPx).roundToInt()
}

/**
 * Height of the bottom-spacer element that rides inside the last lazy item
 * (ENC-1096). The spacer fills the viewport below the active turn down to
 * the target minimum height, less one item spacing. When a spacer is needed,
 * the element also carries that item spacing — the lazy arrangement
 * previously inserted it before the standalone spacer item — so the total
 * trailing geometry is unchanged. When no spacer is needed the element
 * collapses to zero instead of leaving a stray spacing gap behind the last
 * message.
 */
internal fun messageListBottomSpacerElementHeightPx(
    targetMinHeightPx: Float,
    activeTurnContentHeightPx: Int,
    itemSpacingPx: Float,
): Int {
    if (targetMinHeightPx <= 0f) return 0
    val spacingPx = itemSpacingPx.coerceAtLeast(0f)
    val spacerHeightPx =
        maxOf(
            0f,
            targetMinHeightPx - activeTurnContentHeightPx - spacingPx,
        ).roundToInt()
    if (spacerHeightPx <= 0) return 0
    return spacerHeightPx + spacingPx.roundToInt()
}

internal data class MessageListScrollInputs(
    val initialScrollDone: Boolean,
    val messagesNotEmpty: Boolean,
    val latestUserMessageId: String?,
    val lastScrolledUserMessageId: String?,
    val latestUserMessageIndex: Int,
    val messageCount: Int,
)

internal data class QueuedSteerScrollInputs(
    val queuedSteerCount: Int = 0,
    val lastQueuedSteerId: String? = null,
    val lastScrolledQueuedSteerId: String? = null,
)

internal fun resolveMessageListProgrammaticScrollAction(
    messageInputs: MessageListScrollInputs,
    queuedSteerInputs: QueuedSteerScrollInputs = QueuedSteerScrollInputs(),
): MessageListProgrammaticScrollAction {
    val initialScrollDone = messageInputs.initialScrollDone
    val messagesNotEmpty = messageInputs.messagesNotEmpty
    val latestUserMessageId = messageInputs.latestUserMessageId
    val lastScrolledUserMessageId = messageInputs.lastScrolledUserMessageId
    val latestUserMessageIndex = messageInputs.latestUserMessageIndex
    val messageCount = messageInputs.messageCount
    val (queuedSteerCount, lastQueuedSteerId, lastScrolledQueuedSteerId) = queuedSteerInputs
    if (!messagesNotEmpty && queuedSteerCount == 0) return MessageListProgrammaticScrollAction.None

    // Queued steers render after the messages (ENC-1355), so the last lazy
    // index is the last queued bubble while any are queued.
    val lastLazyIndex = messageListLastLazyIndex(messageCount, queuedSteerCount)

    if (!initialScrollDone) {
        val targetLazyIndex =
            if (queuedSteerCount > 0) {
                lastLazyIndex
            } else {
                messageListScrollTargetLazyIndex(
                    messageCount = messageCount,
                    latestUserMessageIndex = latestUserMessageIndex,
                )
            }
        return MessageListProgrammaticScrollAction.ScrollToUserTurn(
            lazyIndex = targetLazyIndex,
            animated = false,
        )
    }

    if (lastQueuedSteerId != null && lastQueuedSteerId != lastScrolledQueuedSteerId) {
        return MessageListProgrammaticScrollAction.ScrollToUserTurn(
            lazyIndex = lastLazyIndex,
            animated = true,
        )
    }

    if ((latestUserMessageId != null) && (latestUserMessageId != lastScrolledUserMessageId)) {
        return MessageListProgrammaticScrollAction.ScrollToUserTurn(
            lazyIndex = latestUserMessageIndex.coerceAtLeast(0),
            animated = true,
        )
    }

    return MessageListProgrammaticScrollAction.None
}

internal sealed interface MessageListFabVisibilityUpdate {
    data class SetVisible(
        val visible: Boolean,
    ) : MessageListFabVisibilityUpdate

    data object ScheduleAutoHide : MessageListFabVisibilityUpdate
}

/**
 * True only when a persisted chat gives way to a different chat.
 * Null occurs only for an empty list. The optimistic sentinel is
 * the new-chat warm-up state: it becomes the real id when the first turn
 * saves, so sentinel to persisted keeps scroll state. Persisted to the
 * sentinel means a fresh chat took over the slot, so it resets.
 */
internal fun shouldResetMessageListScrollState(
    previousChatId: String?,
    newChatId: String?,
): Boolean =
    previousChatId != null &&
        previousChatId != OPTIMISTIC_PENDING_CHAT_ID &&
        previousChatId != newChatId

internal fun resolveMessageListFabVisibilityUpdate(
    isScrollInProgress: Boolean,
    canScrollForward: Boolean,
): MessageListFabVisibilityUpdate =
    when {
        isScrollInProgress -> MessageListFabVisibilityUpdate.SetVisible(visible = canScrollForward)
        !canScrollForward -> MessageListFabVisibilityUpdate.SetVisible(visible = false)
        else -> MessageListFabVisibilityUpdate.ScheduleAutoHide
    }
