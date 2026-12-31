package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.lazy.LazyListState

internal data class MessageListScrollToLatestEffectArgs(
    val chatId: String?,
    val messagesNotEmpty: Boolean,
    val latestUserMessageId: String?,
    val latestUserMessageIndex: Int,
    val messageCount: Int,
    val listState: LazyListState,
    val queuedSteerCount: Int = 0,
    val lastQueuedSteerId: String? = null,
)
