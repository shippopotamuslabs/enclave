package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatModelConfigurationUi
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.QueuedSteerUi
import com.browntowndev.enclave.feature.chat.components.ChatActionCallbacks
import com.browntowndev.enclave.feature.chat.components.QueuedSteerBubble
import com.browntowndev.enclave.feature.chat.components.rememberStableChatActionDelegates
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorRowUi
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import kotlinx.coroutines.launch

// ~2–3 message rows ahead/behind at typical density; avoids retaining ~30 screens off-screen.
private val MessageListLazyCacheWindow = 360.dp
internal val MessageListTopContentPadding = 12.dp

/** Test-visible alias for [MessageListLazyCacheWindow]. */
internal val MessageListLazyCacheWindowDp = MessageListLazyCacheWindow

// ENC-943 (LongMethod, 70 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
// ENC-1437 (LongParameterList, kept): MessageList public hoisting surface (messages, TTS flags, callbacks, steers) called by ChatScreen and previews; grouping would scatter the contract every caller passes explicitly.
@Suppress("LongMethod", "LongParameterList")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageList(
    modifier: Modifier = Modifier,
    topContentPadding: Dp = MessageListTopContentPadding,
    messages: List<ChatMessage>,
    hasActiveIndicator: Boolean,
    hasTtsProviderAssigned: Boolean = false,
    isPlayingTts: Boolean = false,
    isLoadingTts: Boolean = false,
    isPausedTts: Boolean = false,
    isPreview: Boolean = false,
    chatModelConfiguration: ChatModelConfigurationUi,
    chatMode: ChatModeUi = ChatModeUi.DEFAULT,
    onEditMessage: (String) -> Unit = { _: String -> },
    onPlayAudio: (String) -> Unit = {},
    onPauseAudio: () -> Unit = {},
    onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit = { _, _ -> },
    onNavigateToStudio: (
        ids: List<String>,
        uris: List<String>,
        types: List<String>,
        prompts: List<String>,
    ) -> Unit = { _, _, _, _ -> },
    onNavigateToSettings: () -> Unit = {},
    onShareClick: (String) -> Unit = {},
    onStatsClick: (String) -> Unit = {},
    onCouncilSeatClick: ((com.browntowndev.enclave.feature.chat.PipelineStepUi) -> Unit)? = null,
    turnErrorsByMessageId: Map<String, ChatTurnErrorRowUi> = emptyMap(),
    onTurnErrorAction: (Long, ChatTurnErrorAction) -> Unit = { _, _ -> },
    onTurnErrorDismiss: (Long) -> Unit = {},
    queuedSteers: List<QueuedSteerUi> = emptyList(),
    steerEditId: String? = null,
    onQueuedSteerClick: (String) -> Unit = {},
) {
    val onCouncilSeatClickRef = rememberUpdatedState(onCouncilSeatClick)
    val onEditMessageRef = rememberUpdatedState(onEditMessage)
    val actionDelegates =
        rememberStableChatActionDelegates(
            ChatActionCallbacks(
                onPlayAudio = onPlayAudio,
                onPauseAudio = onPauseAudio,
                onArtifactCardClick = onArtifactCardClick,
                onNavigateToStudio = onNavigateToStudio,
                onShareClick = onShareClick,
                onStatsClick = onStatsClick,
            ),
        )
    val onTurnErrorActionRef = rememberUpdatedState(onTurnErrorAction)
    val onTurnErrorDismissRef = rememberUpdatedState(onTurnErrorDismiss)
    val callbacks =
        remember {
            MessageListCallbacks(
                onCouncilSeatClick =
                    if (onCouncilSeatClickRef.value == null) {
                        null
                    } else {
                        { seat: com.browntowndev.enclave.feature.chat.PipelineStepUi ->
                            onCouncilSeatClickRef.value?.invoke(seat)
                        }
                    },
                onEditMessage = { onEditMessageRef.value(it) },
                onPlayAudio = actionDelegates.onPlayAudio,
                onPauseAudio = actionDelegates.onPauseAudio,
                onArtifactCardClick = actionDelegates.onArtifactCardClick,
                onNavigateToStudio = actionDelegates.onNavigateToStudio,
                onShareClick = actionDelegates.onShareClick,
                onStatsClick = actionDelegates.onStatsClick,
                onTurnErrorAction = { id, action -> onTurnErrorActionRef.value(id, action) },
                onTurnErrorDismiss = { id -> onTurnErrorDismissRef.value(id) },
            )
        }
    val listState = rememberMessageListState()

    val latestUserMessageIndex = messages.indexOfLast { it.role == MessageRole.User }
    val latestUserMessageId = messages.getOrNull(latestUserMessageIndex)?.id
    val chatId = messages.firstOrNull()?.chatId

    MessageListScrollToLatestEffect(
        messageListScrollToLatestEffectArgs = MessageListScrollToLatestEffectArgs(
            chatId = chatId,
            messagesNotEmpty = messages.isNotEmpty() || queuedSteers.isNotEmpty(),
            latestUserMessageId = latestUserMessageId,
            latestUserMessageIndex = latestUserMessageIndex,
            messageCount = messages.size,
            listState = listState,
            queuedSteerCount = queuedSteers.size,
            lastQueuedSteerId = queuedSteers.lastOrNull()?.id,
        ),
    )

    if (messages.isEmpty() && queuedSteers.isEmpty() && !hasActiveIndicator) {
        MessageListEmptyContent(
            modifier = modifier,
            topContentPadding = topContentPadding,
            chatModelConfiguration = chatModelConfiguration,
            onNavigateToSettings = onNavigateToSettings,
        )
    } else {
        val heightTracker = remember(chatId) { MessageListHeightTracker() }
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .then(rememberViewportRecordingModifier(heightTracker = heightTracker)),
        ) {
            val bottomContentPadding = 16.dp
            val itemSpacing = 12.dp
            val activeTurnMessageHeightKeys = messageListActiveTurnHeightKeys(messages, latestUserMessageIndex)
            val fabScrollTargetIndex = messageListFabScrollTargetIndex(messages, latestUserMessageIndex, queuedSteers.size)
            val fabVisible = rememberScrollToBottomFabVisible(listState)
            val coroutineScope = rememberCoroutineScope()
            val focusManager = LocalFocusManager.current
            val nestedScrollConnection = rememberMessageListNestedScrollConnection(focusManager)

            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .nestedScroll(nestedScrollConnection),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(itemSpacing),
                contentPadding =
                    PaddingValues(
                        top = topContentPadding,
                        bottom = bottomContentPadding,
                    ),
            ) {
                items(
                    count = messages.size,
                    key = { index -> messages[index].messageListHeightKey() },
                    contentType = { index -> messages[index].role },
                ) { index ->
                    val message = messages[index]
                    // Unconditional Column wrapper (ENC-1096): the item keeps one
                    // composition group path whether or not it is the last row.
                    Column {
                        MessageListItem(
                            messageListItemArgs =
                                MessageListItemArgs(
                                    message = message,
                                    hasTtsProviderAssigned = hasTtsProviderAssigned,
                                    isPlayingTts = isPlayingTts,
                                    isLoadingTts = isLoadingTts,
                                    isPausedTts = isPausedTts,
                                    chatMode = chatMode,
                                    callbacks = callbacks,
                                    isPreview = isPreview,
                                    turnError = turnErrorsByMessageId[message.id],
                                ),
                            modifier =
                                rememberHeightTrackingModifier(
                                    heightKey = message.messageListHeightKey(),
                                    heightTracker = heightTracker,
                                ),
                        )
                        // The bottom spacer fills the viewport below the active
                        // turn; queued bubbles render there instead (ENC-1355),
                        // so the spacer steps aside while any are queued.
                        if (index == messages.lastIndex && latestUserMessageIndex != -1 && queuedSteers.isEmpty()) {
                            MessageListBottomSpacer(
                                heightTracker = heightTracker,
                                activeTurnMessageHeightKeys = activeTurnMessageHeightKeys,
                                verticalContentPadding = topContentPadding + bottomContentPadding,
                                itemSpacing = itemSpacing,
                            )
                        }
                    }
                }
                queuedSteerItems(
                    queuedSteers = queuedSteers,
                    steerEditId = steerEditId,
                    onQueuedSteerClick = onQueuedSteerClick,
                )
            }

            MessageListScrollFab(fabVisible, fabScrollTargetIndex, coroutineScope, listState)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberMessageListState(): LazyListState =
    rememberLazyListState(
        cacheWindow =
            remember {
                LazyLayoutCacheWindow(
                    ahead = MessageListLazyCacheWindow,
                    behind = MessageListLazyCacheWindow,
                )
            },
    )

@Composable
private fun MessageListEmptyContent(
    modifier: Modifier,
    topContentPadding: Dp,
    chatModelConfiguration: ChatModelConfigurationUi,
    onNavigateToSettings: () -> Unit,
) {
    // Only clearance beyond the default in-flow padding shifts the empty
    // state, so the default (non-overlay) rendering is unchanged while
    // the glazed overlay bar gets its measured clearance.
    val emptyStateTopClearance = (topContentPadding - MessageListTopContentPadding).coerceAtLeast(0.dp)
    when (chatModelConfiguration) {
        ChatModelConfigurationUi.UNKNOWN ->
            Box(
                modifier = modifier.padding(top = emptyStateTopClearance).fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                EnclaveCircularProgressIndicator()
            }
        ChatModelConfigurationUi.UNCONFIGURED ->
            UnconfiguredChatState(
                onNavigateToSettings = onNavigateToSettings,
                modifier = modifier.padding(top = emptyStateTopClearance),
            )
        ChatModelConfigurationUi.CONFIGURED ->
            MessageListEmptyState(modifier = modifier.padding(top = emptyStateTopClearance))
    }
}

/**
 * Queued steers at the bottom of the chat in FIFO order (ENC-1355);
 * delivery transitions them into the transcript in place.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.queuedSteerItems(
    queuedSteers: List<QueuedSteerUi>,
    steerEditId: String?,
    onQueuedSteerClick: (String) -> Unit,
) {
    items(
        count = queuedSteers.size,
        key = { index -> "queued-${queuedSteers[index].id}" },
        contentType = { "queuedSteer" },
    ) { index ->
        val queued = queuedSteers[index]
        QueuedSteerBubble(
            text = queued.text,
            position = index + 1,
            isEditing = queued.id == steerEditId,
            onClick = { onQueuedSteerClick(queued.id) },
            modifier = Modifier.padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
        )
    }
}

// Heights live only in the Layout phase (ENC-1096, ENC-1324): items record
// their measured height into the tracker from a layout pass, and the bottom
// spacer reads the committed heights from its own layout pass. The heights
// are snapshot-backed, but the read happens in the spacer's measure, so a
// committed change invalidates only the spacer's measure — nothing is read
// in Composition, so streaming height changes never recompose this scope.
// The viewport height joins the tracker the same way (ENC-1100): the
// outer Box records it from its layout-pass constraints before its
// content is measured, replacing the BoxWithConstraints
// subcomposition that used to supply maxHeight.
private fun messageListActiveTurnHeightKeys(
    messages: List<ChatMessage>,
    latestUserMessageIndex: Int,
): List<String> =
    if (latestUserMessageIndex != -1) {
        messages.subList(latestUserMessageIndex, messages.size).map { message ->
            message.messageListHeightKey()
        }
    } else {
        emptyList()
    }

private fun messageListFabScrollTargetIndex(
    messages: List<ChatMessage>,
    latestUserMessageIndex: Int,
    queuedSteerCount: Int = 0,
): Int =
    if (queuedSteerCount > 0) {
        messageListLastLazyIndex(messages.size, queuedSteerCount)
    } else if (messages.isNotEmpty()) {
        messageListScrollTargetLazyIndex(
            messageCount = messages.size,
            latestUserMessageIndex = latestUserMessageIndex,
        )
    } else {
        -1
    }

@Composable
private fun rememberMessageListNestedScrollConnection(
    focusManager: androidx.compose.ui.focus.FocusManager,
): NestedScrollConnection =
    remember(focusManager) {
        object : NestedScrollConnection {
            override fun onPreScroll(
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (available.y > 0f) {
                    focusManager.clearFocus()
                }
                return Offset.Zero
            }
        }
    }

@Composable
private fun androidx.compose.foundation.layout.BoxScope.MessageListScrollFab(
    fabVisible: Boolean,
    fabScrollTargetIndex: Int,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    listState: LazyListState,
) {
    ScrollToBottomFab(
        visible = fabVisible,
        onClick = {
            if (fabScrollTargetIndex >= 0) {
                coroutineScope.launch {
                    listState.animateScrollToItem(fabScrollTargetIndex)
                }
            }
        },
        modifier =
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 12.dp),
    )
}

/**
 * Height/Lazy item key for a message (ENC-1029). Message ids are UUIDs, unique
 * across chats, so the id alone is the stable key. Prefixing the chat id made
 * the key change on a fresh list when the optimistic sentinel chat id was
 * replaced by the persisted chat id, remounting the row and orphaning its
 * recorded height in the tracker.
 */
internal fun ChatMessage.messageListHeightKey(): String = id
