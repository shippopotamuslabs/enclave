package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.core.ui.component.LibraryDocumentListRowState

data class HistoryChat(
    val id: String,
    val name: String,
    val lastMessageDateTime: String,
    val isPinned: Boolean,
    val isSyncing: Boolean = false,
)

/** A pinned-to-History document row (ENC-1095): shared list-row state. */
@androidx.compose.runtime.Immutable
data class HistoryDocumentUi(
    val id: String,
    val rowState: LibraryDocumentListRowState,
)

data class HistoryUiState(
    val pinnedChats: List<HistoryChat> = emptyList(),
    val pinnedDocuments: List<HistoryDocumentUi> = emptyList(),
    val otherChats: List<HistoryChat> = emptyList(),
    val isLoading: Boolean = false,
    val searchQuery: String = "",
)
