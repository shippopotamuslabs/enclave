package com.browntowndev.enclave.feature.history

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.domain.model.chat.ChatId

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun HistoryRoute(
    onNavigateBack: () -> Unit,
    onNavigateToChat: (String?) -> Unit,
    onNavigateToStudio: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToDocumentItem: (String) -> Unit,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    HistoryScreen(
        uiState = uiState,
        searchQuery = uiState.searchQuery,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onBackClick = onNavigateBack,
        onChatClick = onNavigateToChat,
        onNewChatClick = { onNavigateToChat(null) },
        onStudioClick = onNavigateToStudio,
        onLibraryClick = onNavigateToLibrary,
        onDeleteChat = { viewModel.deleteChat(ChatId(it)) },
        onRenameChat = { id, name -> viewModel.renameChat(ChatId(id), name) },
        onPinChat = { viewModel.pinChat(ChatId(it)) },
        onUnpinChat = { viewModel.unpinChat(ChatId(it)) },
        onDocumentClick = onNavigateToDocumentItem,
        onUnpinDocument = viewModel::unpinDocument,
        onSettingsClick = onNavigateToSettings,
    )
}
