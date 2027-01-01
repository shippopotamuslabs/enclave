package com.browntowndev.enclave.feature.history

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.domain.model.chat.ChatId

@Composable
fun HistoryRoute(
    callbacks: HistoryRouteNavCallbacks,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    HistoryScreen(
        uiState = uiState,
        searchQuery = uiState.searchQuery,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onBackClick = callbacks.onNavigateBack,
        onChatClick = callbacks.onNavigateToChat,
        onNewChatClick = { callbacks.onNavigateToChat(null) },
        onStudioClick = callbacks.onNavigateToStudio,
        onLibraryClick = callbacks.onNavigateToLibrary,
        onDeleteChat = { viewModel.deleteChat(ChatId(it)) },
        onRenameChat = { id, name -> viewModel.renameChat(ChatId(id), name) },
        onPinChat = { viewModel.pinChat(ChatId(it)) },
        onUnpinChat = { viewModel.unpinChat(ChatId(it)) },
        onDocumentClick = callbacks.onNavigateToDocumentItem,
        onUnpinDocument = viewModel::unpinDocument,
        onSettingsClick = callbacks.onNavigateToSettings,
    )
}
