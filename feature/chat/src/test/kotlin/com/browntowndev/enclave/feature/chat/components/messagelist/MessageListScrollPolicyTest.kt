package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.mapping.OPTIMISTIC_PENDING_CHAT_ID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Message list scroll policy")
class MessageListScrollPolicyTest {
    private val userId = "user-1"
    private val otherUserId = "user-2"

    @Test
    fun `initial open scrolls to latest user turn without animation`() {
        val action =
            resolveMessageListProgrammaticScrollAction(
                messageInputs =
                    MessageListScrollInputs(
                        initialScrollDone = false,
                        messagesNotEmpty = true,
                        latestUserMessageId = userId,
                        lastScrolledUserMessageId = null,
                        latestUserMessageIndex = 3,
                        messageCount = 5,
                    ),
            )

        assertEquals(
            MessageListProgrammaticScrollAction.ScrollToUserTurn(lazyIndex = 3, animated = false),
            action,
        )
    }

    @Test
    fun `new user message scrolls to user row with animation`() {
        val action =
            resolveMessageListProgrammaticScrollAction(
                messageInputs =
                    MessageListScrollInputs(
                        initialScrollDone = true,
                        messagesNotEmpty = true,
                        latestUserMessageId = otherUserId,
                        lastScrolledUserMessageId = userId,
                        latestUserMessageIndex = 5,
                        messageCount = 7,
                    ),
            )

        assertEquals(
            MessageListProgrammaticScrollAction.ScrollToUserTurn(lazyIndex = 5, animated = true),
            action,
        )
    }

    @Test
    fun `streaming token updates do not trigger programmatic scroll`() {
        val action =
            resolveMessageListProgrammaticScrollAction(
                messageInputs =
                    MessageListScrollInputs(
                        initialScrollDone = true,
                        messagesNotEmpty = true,
                        latestUserMessageId = userId,
                        lastScrolledUserMessageId = userId,
                        latestUserMessageIndex = 3,
                        messageCount = 5,
                    ),
            )

        assertEquals(MessageListProgrammaticScrollAction.None, action)
    }

    @Test
    fun `assistant completion does not trigger programmatic scroll`() {
        val action =
            resolveMessageListProgrammaticScrollAction(
                messageInputs =
                    MessageListScrollInputs(
                        initialScrollDone = true,
                        messagesNotEmpty = true,
                        latestUserMessageId = userId,
                        lastScrolledUserMessageId = userId,
                        latestUserMessageIndex = 3,
                        messageCount = 5,
                    ),
            )

        assertEquals(MessageListProgrammaticScrollAction.None, action)
    }

    @Test
    fun `null to persisted chat does not reset scroll state`() {
        assertFalse(
            shouldResetMessageListScrollState(previousChatId = null, newChatId = "chat-1"),
        )
    }

    @Test
    fun `persisted to different persisted chat resets scroll state`() {
        assertTrue(
            shouldResetMessageListScrollState(previousChatId = "chat-1", newChatId = "chat-2"),
        )
    }

    @Test
    fun `same persisted chat does not reset scroll state`() {
        assertFalse(
            shouldResetMessageListScrollState(previousChatId = "chat-1", newChatId = "chat-1"),
        )
    }

    @Test
    fun `null to null does not reset scroll state`() {
        assertFalse(
            shouldResetMessageListScrollState(previousChatId = null, newChatId = null),
        )
    }

    @Test
    fun `persisted to null resets scroll state`() {
        assertTrue(
            shouldResetMessageListScrollState(previousChatId = "chat-1", newChatId = null),
        )
    }

    @Test
    fun `optimistic sentinel to persisted chat does not reset scroll state`() {
        assertFalse(
            shouldResetMessageListScrollState(
                previousChatId = OPTIMISTIC_PENDING_CHAT_ID,
                newChatId = "chat-1",
            ),
        )
    }

    @Test
    fun `persisted to optimistic sentinel resets scroll state`() {
        assertTrue(
            shouldResetMessageListScrollState(
                previousChatId = "chat-1",
                newChatId = OPTIMISTIC_PENDING_CHAT_ID,
            ),
        )
    }

    @Test
    fun `empty messages do not trigger programmatic scroll`() {
        val action =
            resolveMessageListProgrammaticScrollAction(
                messageInputs =
                    MessageListScrollInputs(
                        initialScrollDone = false,
                        messagesNotEmpty = false,
                        latestUserMessageId = null,
                        lastScrolledUserMessageId = null,
                        latestUserMessageIndex = -1,
                        messageCount = 0,
                    ),
            )

        assertEquals(MessageListProgrammaticScrollAction.None, action)
    }

    @Test
    fun `active interaction height leaves only vertical content padding below viewport`() {
        val minHeight =
            activeInteractionMinHeight(
                viewportHeight = 720.dp,
                verticalContentPadding = 16.dp,
            )

        assertEquals(704.dp, minHeight)
    }

    @Test
    fun `active turn content height includes measured rows and spacing`() {
        val contentHeightPx =
            messageListActiveTurnContentHeightPx(
                itemHeightsPx = listOf(96, 220, 80),
                itemSpacingPx = 12f,
            )

        assertEquals(420, contentHeightPx)
    }

    @Test
    fun `bottom spacer element fills remaining viewport below active turn`() {
        // Spacer is 704 - 108 - 12 = 584; the element also carries the 12px
        // item spacing, so the active turn plus the element reach 704.
        val elementHeightPx =
            messageListBottomSpacerElementHeightPx(
                targetMinHeightPx = 704f,
                activeTurnContentHeightPx = 108,
                itemSpacingPx = 12f,
            )

        assertEquals(596, elementHeightPx)
    }

    @Test
    fun `bottom spacer element collapses when active turn fills viewport`() {
        val elementHeightPx =
            messageListBottomSpacerElementHeightPx(
                targetMinHeightPx = 704f,
                activeTurnContentHeightPx = 720,
                itemSpacingPx = 12f,
            )

        assertEquals(0, elementHeightPx)
    }

    @Test
    fun `fab is visible while scrolling when list can scroll forward`() {
        val update =
            resolveMessageListFabVisibilityUpdate(
                isScrollInProgress = true,
                canScrollForward = true,
            )

        assertEquals(MessageListFabVisibilityUpdate.SetVisible(true), update)
    }

    @Test
    fun `fab hides when scrolled to bottom`() {
        val update =
            resolveMessageListFabVisibilityUpdate(
                isScrollInProgress = false,
                canScrollForward = false,
            )

        assertEquals(MessageListFabVisibilityUpdate.SetVisible(false), update)
    }

    @Test
    fun `fab schedules auto hide after scroll stops above bottom`() {
        val update =
            resolveMessageListFabVisibilityUpdate(
                isScrollInProgress = false,
                canScrollForward = true,
            )

        assertEquals(MessageListFabVisibilityUpdate.ScheduleAutoHide, update)
    }

    // ENC-1355: queued steers render after the messages, so a new queued
    // steer scrolls to the last lazy index (messages + queued - 1).
    @Test
    fun `new queued steer scrolls to the last queued bubble with animation`() {
        val action =
            resolveMessageListProgrammaticScrollAction(
                messageInputs =
                    MessageListScrollInputs(
                        initialScrollDone = true,
                        messagesNotEmpty = true,
                        latestUserMessageId = userId,
                        lastScrolledUserMessageId = userId,
                        latestUserMessageIndex = 3,
                        messageCount = 5,
                    ),
                queuedSteerInputs =
                    QueuedSteerScrollInputs(
                        queuedSteerCount = 2,
                        lastQueuedSteerId = "queued-2",
                        lastScrolledQueuedSteerId = "queued-1",
                    ),
            )

        assertEquals(
            MessageListProgrammaticScrollAction.ScrollToUserTurn(lazyIndex = 6, animated = true),
            action,
        )
    }

    @Test
    fun `already scrolled queued steer does not trigger programmatic scroll`() {
        val action =
            resolveMessageListProgrammaticScrollAction(
                messageInputs =
                    MessageListScrollInputs(
                        initialScrollDone = true,
                        messagesNotEmpty = true,
                        latestUserMessageId = userId,
                        lastScrolledUserMessageId = userId,
                        latestUserMessageIndex = 3,
                        messageCount = 5,
                    ),
                queuedSteerInputs =
                    QueuedSteerScrollInputs(
                        queuedSteerCount = 1,
                        lastQueuedSteerId = "queued-1",
                        lastScrolledQueuedSteerId = "queued-1",
                    ),
            )

        assertEquals(MessageListProgrammaticScrollAction.None, action)
    }

    @Test
    fun `last lazy index counts queued items after messages`() {
        assertEquals(6, messageListLastLazyIndex(messageCount = 5, queuedSteerCount = 2))
        assertEquals(1, messageListLastLazyIndex(messageCount = 0, queuedSteerCount = 2))
        assertEquals(4, messageListLastLazyIndex(messageCount = 5, queuedSteerCount = 0))
        assertEquals(0, messageListLastLazyIndex(messageCount = 0, queuedSteerCount = 0))
    }

    @Test
    fun `initial open with queued steers scrolls to the last queued bubble without animation`() {
        val action =
            resolveMessageListProgrammaticScrollAction(
                messageInputs =
                    MessageListScrollInputs(
                        initialScrollDone = false,
                        messagesNotEmpty = true,
                        latestUserMessageId = userId,
                        lastScrolledUserMessageId = null,
                        latestUserMessageIndex = 3,
                        messageCount = 5,
                    ),
                queuedSteerInputs =
                    QueuedSteerScrollInputs(
                        queuedSteerCount = 2,
                        lastQueuedSteerId = "queued-2",
                        lastScrolledQueuedSteerId = null,
                    ),
            )

        assertEquals(
            MessageListProgrammaticScrollAction.ScrollToUserTurn(lazyIndex = 6, animated = false),
            action,
        )
    }
}
