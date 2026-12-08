package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ShareState

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ShareBottomSheet(
    shareState: ShareState,
    onShareTurn: () -> Unit,
    onShareFullChat: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (shareState is ShareState.ShowingSheet || shareState is ShareState.Loading || shareState is ShareState.Error) {
        EnclaveModalBottomSheet(
            onDismissRequest = onDismiss,
        ) {
            ShareBottomSheetContent(
                shareState = shareState,
                onShareTurn = onShareTurn,
                onShareFullChat = onShareFullChat,
            )
        }
    }
}

/**
 * Inner content of [ShareBottomSheet], split out so screenshot tests can
 * stage it inside the exact ENC-443 spec sheet chrome (the live
 * `EnclaveModalBottomSheet` records blank in the preview harness).
 */
@Composable
internal fun ShareBottomSheetContent(
    shareState: ShareState,
    onShareTurn: () -> Unit,
    onShareFullChat: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = 32.dp),
    ) {
        Text(
            text = "Share Conversation",
            style = EnclaveThemeAccessor.spec.typography.titleLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.padding(16.dp),
        )

        if (shareState is ShareState.Loading) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                EnclaveCircularProgressIndicator()
            }
        } else {
            ShareOptionRow(
                icon = Icons.Default.Share,
                title = "Share this message pair",
                description = "Shares only the selected user message and assistant response.",
                onClick = onShareTurn,
            )

            ShareOptionRow(
                icon = Icons.Default.Chat,
                title = "Share full conversation",
                description = "Shares the entire chat history.",
                onClick = onShareFullChat,
            )

            if (shareState is ShareState.Error) {
                Text(
                    text = shareState.message,
                    color = EnclaveThemeAccessor.colors.error,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun ShareOptionRow(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.accent,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            Text(
                text = title,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Text(
                text = description,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}
