package com.browntowndev.enclave.feature.history

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.rememberEnclaveShimmer

internal const val HISTORY_SKELETON_CONTENT_TYPE = "history_skeleton"
private const val HISTORY_CHAT_CONTENT_TYPE = "history_chat"

internal fun historyChatContentType(chat: HistoryChat): String =
    if (chat.isSyncing) HISTORY_SKELETON_CONTENT_TYPE else HISTORY_CHAT_CONTENT_TYPE

internal sealed interface HistoryOptionsState {
    data object Hidden : HistoryOptionsState

    data class Sheet(
        val chat: HistoryChat,
    ) : HistoryOptionsState

    data class Dialog(
        val chat: HistoryChat,
    ) : HistoryOptionsState
}

// ENC-1438 (LongParameterList, 15 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onBackClick: () -> Unit,
    onChatClick: (String) -> Unit,
    onNewChatClick: () -> Unit,
    onStudioClick: () -> Unit,
    onLibraryClick: () -> Unit,
    onDeleteChat: (String) -> Unit,
    onRenameChat: (String, String) -> Unit,
    onPinChat: (String) -> Unit,
    onUnpinChat: (String) -> Unit,
    onDocumentClick: (String) -> Unit,
    onUnpinDocument: (String) -> Unit,
    onSettingsClick: () -> Unit,
) {
    var optionsState by remember { mutableStateOf<HistoryOptionsState>(HistoryOptionsState.Hidden) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Always compute shimmer — used for loading skeleton AND inline syncing items
    val shimmer = rememberEnclaveShimmer(label = "shimmer")

    // Glass-host route (ENC-425, ENC-421 seam): with an EnclaveGlassHost
    // above (ChatNavGraph) and the Tonal family, the content column is the
    // shared haze source and HistoryTopBar glazes over the chat list
    // scrolling beneath it; without a host (previews) or under Neo the seam
    // stays inactive and the bar renders solid in-flow. The list owns the
    // measured top clearance (chrome.top) only in overlay mode; the
    // scaffold applies the in-flow top padding itself otherwise.
    EnclaveTabScaffold(
        topBar = {
            EnclaveAppBarChrome {
                HistoryTopBar(
                    searchQuery = searchQuery,
                    onSearchQueryChange = onSearchQueryChange,
                    onBackClick = onBackClick,
                    onSettingsClick = onSettingsClick,
                )
            }
        },
        overlayTopBar = true,
        horizontalPadding = 0.dp,
    ) { chrome ->
        HistoryListSection(
            historyListSectionArgs =
                HistoryListSectionArgs(
                    uiState = uiState,
                    shimmer = shimmer,
                    topPadding = chrome.top,
                    navCallbacks =
                        HistoryNavCallbacks(
                            onNewChatClick = onNewChatClick,
                            onStudioClick = onStudioClick,
                            onLibraryClick = onLibraryClick,
                            onDocumentClick = onDocumentClick,
                            onUnpinDocument = onUnpinDocument,
                        ),
                    onChatClick = onChatClick,
                    onShowOptions = { optionsState = HistoryOptionsState.Sheet(it) },
                ),
        )
    }

    HistoryOptionsHost(
        historyOptionsHostArgs =
            HistoryOptionsHostArgs(
                optionsState = optionsState,
                sheetState = sheetState,
                onDismissSheet = {
                    if (optionsState is HistoryOptionsState.Sheet) {
                        optionsState = HistoryOptionsState.Hidden
                    }
                },
                onOptionsStateChange = { optionsState = it },
                onRenameChat = onRenameChat,
                onUnpinChat = onUnpinChat,
                onPinChat = onPinChat,
                onDeleteChat = onDeleteChat,
            ),
    )
}

private data class HistoryListSectionArgs(
    val uiState: HistoryUiState,
    val shimmer: com.browntowndev.enclave.core.ui.component.EnclaveShimmer,
    val topPadding: androidx.compose.ui.unit.Dp,
    val navCallbacks: HistoryNavCallbacks,
    val onChatClick: (String) -> Unit,
    val onShowOptions: (HistoryChat) -> Unit,
)

@Composable
private fun HistoryListSection(historyListSectionArgs: HistoryListSectionArgs) {
    val navigationBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                top = historyListSectionArgs.topPadding,
                bottom = navigationBarsBottom,
            ),
    ) {
        historyListContent(
            uiState = historyListSectionArgs.uiState,
            shimmer = historyListSectionArgs.shimmer,
            navCallbacks = historyListSectionArgs.navCallbacks,
            onChatClick = historyListSectionArgs.onChatClick,
            onShowOptions = historyListSectionArgs.onShowOptions,
        )
    }
}

private class HistoryNavCallbacks(
    val onNewChatClick: () -> Unit,
    val onStudioClick: () -> Unit,
    val onLibraryClick: () -> Unit,
    val onDocumentClick: (String) -> Unit,
    val onUnpinDocument: (String) -> Unit,
)

private fun androidx.compose.foundation.lazy.LazyListScope.historyListContent(
    uiState: HistoryUiState,
    shimmer: com.browntowndev.enclave.core.ui.component.EnclaveShimmer,
    navCallbacks: HistoryNavCallbacks,
    onChatClick: (String) -> Unit,
    onShowOptions: (HistoryChat) -> Unit,
) {
    item {
        HistoryNavSection(
            onNewChatClick = navCallbacks.onNewChatClick,
            onStudioClick = navCallbacks.onStudioClick,
            onLibraryClick = navCallbacks.onLibraryClick,
        )
    }
    if (uiState.isLoading) {
        historySkeletonItems(shimmer = shimmer)
    } else {
        if (uiState.pinnedChats.isNotEmpty() || uiState.pinnedDocuments.isNotEmpty()) {
            historyChatSection(
                header = "Pinned",
                chats = uiState.pinnedChats,
                callbacks =
                    HistoryChatSectionCallbacks(
                        shimmer = shimmer,
                        onChatClick = onChatClick,
                        onShowOptions = onShowOptions,
                    ),
                documentArgs =
                    HistoryDocumentSectionArgs(
                        documents = uiState.pinnedDocuments,
                        onDocumentClick = navCallbacks.onDocumentClick,
                        onUnpinDocument = navCallbacks.onUnpinDocument,
                    ),
            )
        }
        if (uiState.otherChats.isNotEmpty()) {
            historyChatSection(
                header = "Recent",
                chats = uiState.otherChats,
                callbacks =
                    HistoryChatSectionCallbacks(
                        shimmer = shimmer,
                        onChatClick = onChatClick,
                        onShowOptions = onShowOptions,
                    ),
                documentArgs =
                    HistoryDocumentSectionArgs(
                        documents = emptyList(),
                        onDocumentClick = {},
                        onUnpinDocument = {},
                    ),
            )
        }
    }
}
