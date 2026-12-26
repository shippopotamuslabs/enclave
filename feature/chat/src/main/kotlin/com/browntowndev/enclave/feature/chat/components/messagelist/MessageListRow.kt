package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorRowUi

/**
 * One message-list row: the message item plus, on the last row of a chat with
 * a user turn, the layout-phase bottom spacer (ENC-1096).
 *
 * The [Column] wrapper is unconditional so [MessageListItem]'s composition
 * group path never changes when a row gains or loses last position; the
 * spacer is only composed as the second child when [showBottomSpacer] is set,
 * which does not move the first child's group.
 */
@Suppress("LongParameterList")
@Composable
internal fun MessageListRow(
    message: ChatMessage,
    activeToolCallBanner: ToolCallBannerUi?,
    hasTtsProviderAssigned: Boolean,
    isPlayingTts: Boolean,
    isLoadingTts: Boolean,
    isPausedTts: Boolean,
    chatMode: ChatModeUi,
    callbacks: MessageListCallbacks,
    isPreview: Boolean,
    heightTracker: MessageListHeightTracker,
    showBottomSpacer: Boolean,
    activeTurnMessageHeightKeys: List<String>,
    verticalContentPadding: Dp,
    itemSpacing: Dp,
    turnError: ChatTurnErrorRowUi? = null,
) {
    val heightKey = message.messageListHeightKey()
    Column {
        MessageListItem(
            messageListItemArgs = MessageListItemArgs(
                message = message,
                activeToolCallBanner = activeToolCallBanner,
                hasTtsProviderAssigned = hasTtsProviderAssigned,
                isPlayingTts = isPlayingTts,
                isLoadingTts = isLoadingTts,
                isPausedTts = isPausedTts,
                chatMode = chatMode,
                callbacks = callbacks,
                isPreview = isPreview,
                turnError = turnError,
            ),
            modifier = rememberHeightTrackingModifier(heightKey = heightKey, heightTracker = heightTracker),
        )
        if (showBottomSpacer) {
            MessageListBottomSpacer(
                heightTracker = heightTracker,
                activeTurnMessageHeightKeys = activeTurnMessageHeightKeys,
                verticalContentPadding = verticalContentPadding,
                itemSpacing = itemSpacing,
            )
        }
    }
}
