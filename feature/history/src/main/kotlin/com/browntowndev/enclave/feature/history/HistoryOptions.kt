package com.browntowndev.enclave.feature.history

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveActionRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
fun DeleteConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Delete Chat?",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(text = "This chat will be permanently deleted. This action cannot be undone.")
        },
        confirmButton = {
            EnclaveTextButton(
                text = "Delete",
                onClick = onConfirm,
                color = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.testTag("ConfirmDeleteButton"),
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = "Cancel",
                onClick = onDismiss,
                color = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.testTag("CancelDeleteButton"),
            )
        },
        modifier = modifier,
    )
}

@Composable
internal fun ChatOptionsContent(
    isPinned: Boolean,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onUnpin: () -> Unit,
    onPin: () -> Unit,
) {
    // ENC-1069 (ENC-1049): the sheet-local BottomSheetOption rows are now
    // EnclaveActionRow rows (transparent fill, plain tinted glyph); row
    // metrics grow to the shared row padding (accepted per ENC-1049 Q6).
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = 32.dp),
    ) {
        ChatOptionRow(
            title = "Delete",
            icon = Icons.Default.Delete,
            contentColor = EnclaveThemeAccessor.colors.error,
            onClick = onDelete,
            modifier = Modifier.testTag("DeleteOption"),
        )
        ChatOptionRow(
            title = "Rename",
            icon = Icons.Default.Edit,
            contentColor = EnclaveThemeAccessor.colors.textPrimary,
            onClick = onRename,
        )
        if (isPinned) {
            ChatOptionRow(
                title = "Unpin",
                icon = Icons.Outlined.PushPin,
                contentColor = EnclaveThemeAccessor.colors.textPrimary,
                onClick = onUnpin,
            )
        } else {
            ChatOptionRow(
                title = "Pin",
                icon = Icons.Default.PushPin,
                contentColor = EnclaveThemeAccessor.colors.textPrimary,
                onClick = onPin,
            )
        }
    }
}

@Composable
private fun ChatOptionRow(
    title: String,
    icon: ImageVector,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveActionRow(
        title = title,
        onClick = onClick,
        modifier = modifier,
        titleColor = contentColor,
        containerColor = Color.Transparent,
        leadingContent = {
            Icon(imageVector = icon, contentDescription = null, tint = contentColor)
        },
    )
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
