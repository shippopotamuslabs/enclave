package com.browntowndev.enclave.presentation.navigation

data class ChatNavActions(
    val onNavigateToHistory: () -> Unit,
    val onNewChatFromChat: () -> Unit,
    val onNewChatFromShared: () -> Unit,
    val onNavigateToStudio: (
        ids: List<String>,
        uris: List<String>,
        types: List<String>,
        prompts: List<String>,
    ) -> Unit,
    val onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    val onNavigateToImportedChat: (com.browntowndev.enclave.domain.model.chat.ChatId) -> Unit = {},
    val onNavigateToSettings: () -> Unit = {},
    val onNavigateToWorkbench: () -> Unit = {},
    val onNavigateToWorkbenchReview: (String) -> Unit = {},
    val onNavigateToWorkingDiff: (String) -> Unit = {},
    val onNavigateToPullRequest: (String) -> Unit = {},
)

data class HistoryNavActions(
    val onNavigateBack: () -> Unit,
    val onNavigateToChat: (String?) -> Unit,
    val onNavigateToStudio: () -> Unit,
    val onNavigateToGallery: () -> Unit,
    val onNavigateToSettings: () -> Unit,
)

data class StudioNavActions(
    val onNavigateToHistory: () -> Unit,
    val onNavigateToGallery: () -> Unit,
    val onNavigateBack: () -> Unit,
    val onNavigateToStudioDetail: (assetId: String) -> Unit,
    val onNavigateToGalleryDetail: (albumId: String, assetId: String) -> Unit,
    val onSendToStudioFromGallery: (assetId: String, mode: String, prompt: String?) -> Unit,
    val onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    val onNavigateToSettings: () -> Unit,
)
