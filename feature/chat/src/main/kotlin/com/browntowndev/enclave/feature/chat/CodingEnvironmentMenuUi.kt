package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Immutable

/**
 * Presentation model for the deterministic coding environment entry in the chat
 * top bar overflow menu (ENC-815). Null keeps general chats free of coding chrome.
 */
@Immutable
data class CodingEnvironmentMenuUi(
    val activeEnvironment: String? = null,
    val onClick: () -> Unit = {},
)
