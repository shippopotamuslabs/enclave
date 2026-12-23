package com.browntowndev.enclave.feature.history

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
internal fun HistoryNavSection(
    onNewChatClick: () -> Unit,
    onStudioClick: () -> Unit,
    onGalleryClick: () -> Unit,
) {
    EnclaveSettingsSection(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                .padding(top = 8.dp, bottom = ShippopotamusSpacing.s16),
    ) {
        EnclaveNavRow(
            title = "New Chat",
            icon = Icons.Default.Edit,
            onClick = onNewChatClick,
        )
        EnclaveNavRow(
            title = "Studio",
            icon = Icons.Default.AutoAwesome,
            onClick = onStudioClick,
        )
        EnclaveNavRow(
            title = "Gallery",
            icon = Icons.Default.PhotoLibrary,
            onClick = onGalleryClick,
        )
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.historySkeletonItems(
    shimmer: com.browntowndev.enclave.core.ui.component.EnclaveShimmer,
) {
    items(5, key = { index -> "history-skeleton-$index" }, contentType = { HISTORY_SKELETON_CONTENT_TYPE }) {
        HistoryChatSkeletonItem(
            shimmer = shimmer,
            modifier = historyListItemModifier(),
        )
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.historyChatSection(
    header: String,
    chats: List<HistoryChat>,
    shimmer: com.browntowndev.enclave.core.ui.component.EnclaveShimmer,
    onChatClick: (String) -> Unit,
    onShowOptions: (HistoryChat) -> Unit,
) {
    item {
        EnclaveSectionHeader(
            text = header,
            modifier = Modifier.padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
        )
    }
    items(
        items = chats,
        key = { it.id },
        contentType = { chat -> historyChatContentType(chat) },
    ) { chat ->
        if (chat.isSyncing) {
            HistoryChatSkeletonItem(
                shimmer = shimmer,
                modifier = historyListItemModifier(),
            )
        } else {
            HistoryChatItem(
                chat = chat,
                onClick = { onChatClick(chat.id) },
                onShowOptions = { onShowOptions(chat) },
                modifier = historyListItemModifier(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
internal data class HistoryOptionsHostArgs(
    val optionsState: HistoryOptionsState,
    val sheetState: androidx.compose.material3.SheetState,
    val onDismissSheet: () -> Unit,
    val onOptionsStateChange: (HistoryOptionsState) -> Unit,
    val onRenameChat: (String, String) -> Unit,
    val onUnpinChat: (String) -> Unit,
    val onPinChat: (String) -> Unit,
    val onDeleteChat: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryOptionsHost(
    historyOptionsHostArgs: HistoryOptionsHostArgs,
) {
    when (val state = historyOptionsHostArgs.optionsState) {
        is HistoryOptionsState.Hidden -> {}
        is HistoryOptionsState.Sheet -> {
            EnclaveModalBottomSheet(
                onDismissRequest = historyOptionsHostArgs.onDismissSheet,
                sheetState = historyOptionsHostArgs.sheetState,
                modifier = Modifier.testTag("ChatOptionsBottomSheet"),
            ) {
                ChatOptionsContent(
                    isPinned = state.chat.isPinned,
                    onDelete = {
                        historyOptionsHostArgs.onOptionsStateChange(HistoryOptionsState.Dialog(state.chat))
                    },
                    onRename = {
                        historyOptionsHostArgs.onRenameChat(state.chat.id, "Renamed Chat")
                        historyOptionsHostArgs.onOptionsStateChange(HistoryOptionsState.Hidden)
                    },
                    onUnpin = {
                        historyOptionsHostArgs.onUnpinChat(state.chat.id)
                        historyOptionsHostArgs.onOptionsStateChange(HistoryOptionsState.Hidden)
                    },
                    onPin = {
                        historyOptionsHostArgs.onPinChat(state.chat.id)
                        historyOptionsHostArgs.onOptionsStateChange(HistoryOptionsState.Hidden)
                    },
                )
            }
        }
        is HistoryOptionsState.Dialog -> {
            DeleteConfirmationDialog(
                onConfirm = {
                    historyOptionsHostArgs.onDeleteChat(state.chat.id)
                    historyOptionsHostArgs.onOptionsStateChange(HistoryOptionsState.Hidden)
                },
                onDismiss = {
                    historyOptionsHostArgs.onOptionsStateChange(HistoryOptionsState.Hidden)
                },
                modifier = Modifier.testTag("DeleteConfirmationDialog"),
            )
        }
    }
}

@Composable
private fun historyListItemModifier(): Modifier =
    Modifier
        .fillMaxWidth()
        .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
        .padding(bottom = ShippopotamusSpacing.s4)
