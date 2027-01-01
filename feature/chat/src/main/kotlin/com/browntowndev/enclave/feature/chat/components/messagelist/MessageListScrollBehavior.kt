package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds


private fun MessageListScrollToLatestEffectArgs.resolveScrollAction(
    initialScrollDone: Boolean,
    lastScrolledUserMessageId: String?,
    lastScrolledQueuedSteerId: String?,
): MessageListProgrammaticScrollAction =
    resolveMessageListProgrammaticScrollAction(
        messageInputs =
            MessageListScrollInputs(
                initialScrollDone = initialScrollDone,
                messagesNotEmpty = messagesNotEmpty,
                latestUserMessageId = latestUserMessageId,
                lastScrolledUserMessageId = lastScrolledUserMessageId,
                latestUserMessageIndex = latestUserMessageIndex,
                messageCount = messageCount,
            ),
        queuedSteerInputs =
            QueuedSteerScrollInputs(
                queuedSteerCount = queuedSteerCount,
                lastQueuedSteerId = lastQueuedSteerId,
                lastScrolledQueuedSteerId = lastScrolledQueuedSteerId,
            ),
    )

@Composable
internal fun MessageListScrollToLatestEffect(
    messageListScrollToLatestEffectArgs: MessageListScrollToLatestEffectArgs,
) {
    // Adjust state when the chat changes. Null (empty list) and the
    // optimistic sentinel to persisted keep state; persisted to a different
    // chat resets it. See shouldResetMessageListScrollState.
    var initialScrollDone by remember { mutableStateOf(value = false) }
    var lastScrolledUserMessageId by remember { mutableStateOf<String?>(null) }
    var lastScrolledQueuedSteerId by remember { mutableStateOf<String?>(null) }
    var previousChatId by remember { mutableStateOf(messageListScrollToLatestEffectArgs.chatId) }
    if (
        shouldResetMessageListScrollState(
            previousChatId = previousChatId,
            newChatId = messageListScrollToLatestEffectArgs.chatId,
        )
    ) {
        initialScrollDone = false
        lastScrolledUserMessageId = null
        lastScrolledQueuedSteerId = null
    }
    if (previousChatId != messageListScrollToLatestEffectArgs.chatId) {
        previousChatId = messageListScrollToLatestEffectArgs.chatId
    }

    LaunchedEffect(
        messageListScrollToLatestEffectArgs.chatId,
        messageListScrollToLatestEffectArgs.messagesNotEmpty,
        messageListScrollToLatestEffectArgs.latestUserMessageId,
        messageListScrollToLatestEffectArgs.latestUserMessageIndex,
        messageListScrollToLatestEffectArgs.messageCount,
        messageListScrollToLatestEffectArgs.queuedSteerCount,
        messageListScrollToLatestEffectArgs.lastQueuedSteerId,
    ) {
        when (
            val action =
                messageListScrollToLatestEffectArgs.resolveScrollAction(
                    initialScrollDone = initialScrollDone,
                    lastScrolledUserMessageId = lastScrolledUserMessageId,
                    lastScrolledQueuedSteerId = lastScrolledQueuedSteerId,
                )
        ) {
            MessageListProgrammaticScrollAction.None -> Unit
            is MessageListProgrammaticScrollAction.ScrollToUserTurn -> {
                if (action.animated) {
                    withFrameNanos { }
                    messageListScrollToLatestEffectArgs.listState.animateScrollToItem(action.lazyIndex)
                } else {
                    messageListScrollToLatestEffectArgs.listState.scrollToItem(action.lazyIndex)
                }
                initialScrollDone = true
                lastScrolledUserMessageId = messageListScrollToLatestEffectArgs.latestUserMessageId
                lastScrolledQueuedSteerId = messageListScrollToLatestEffectArgs.lastQueuedSteerId
            }
        }
    }
}

@Composable
internal fun rememberScrollToBottomFabVisible(listState: LazyListState): Boolean {
    var fabVisible by remember { mutableStateOf(value = false) }
    var fabAutoHideSignal by remember { mutableIntStateOf(0) }

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.isScrollInProgress to listState.canScrollForward
        }.collect { (isScrolling, canScrollForward) ->
            when (
                val update =
                    resolveMessageListFabVisibilityUpdate(
                        isScrollInProgress = isScrolling,
                        canScrollForward = canScrollForward,
                    )
            ) {
                is MessageListFabVisibilityUpdate.SetVisible -> fabVisible = update.visible
                MessageListFabVisibilityUpdate.ScheduleAutoHide -> fabAutoHideSignal++
            }
        }
    }
    LaunchedEffect(fabAutoHideSignal) {
        if (fabAutoHideSignal > 0) {
            delay(3.seconds)
            fabVisible = false
        }
    }
    return fabVisible
}
