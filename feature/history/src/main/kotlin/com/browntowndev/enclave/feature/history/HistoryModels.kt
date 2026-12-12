package com.browntowndev.enclave.feature.history

data class HistoryChat(
    val id: String,
    val name: String,
    val lastMessageDateTime: String,
    val isPinned: Boolean,
    val isSyncing: Boolean = false,
)

data class HistoryUiState(
    val pinnedChats: List<HistoryChat> = emptyList(),
    val otherChats: List<HistoryChat> = emptyList(),
    val isLoading: Boolean = false,
    val searchQuery: String = "",
)
