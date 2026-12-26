package com.browntowndev.enclave.feature.chat.components.error

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusComponentMetrics
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.CHAT_UNCONFIGURED_CTA
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction

fun ChatTurnErrorAction.label(): String =
    when (this) {
        ChatTurnErrorAction.OPEN_SETTINGS -> CHAT_UNCONFIGURED_CTA
        ChatTurnErrorAction.PICK_ANOTHER_MODEL -> "Pick another model"
        ChatTurnErrorAction.RETRY -> "Retry"
        ChatTurnErrorAction.UPGRADE -> "Upgrade"
    }

data class ChatTurnErrorUi(
    val id: String,
    val title: String,
    val body: String,
    val primaryAction: ChatTurnErrorAction? = null,
    val correlationId: String? = null,
)

/** Row-level UI model passed to the message list so ViewModel queue state stays out of composables. */
@Immutable
data class ChatTurnErrorRowUi(
    val noticeId: Long,
    val statusLabel: String,
    val canRetry: Boolean,
    val cardVisible: Boolean,
    val error: ChatTurnErrorUi,
)

/**
 * Single dismissible inline error surface tied to a failed chat turn.
 * Never stored in the transcript or message database.
 */
@Composable
fun ChatTurnErrorSurface(
    error: ChatTurnErrorUi,
    onAction: (ChatTurnErrorAction) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EnclaveThemeAccessor.colors
    EnclaveSurface(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        color = colors.surfaceRaised,
        shape = EnclaveThemeAccessor.shapes.panel,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = ShippopotamusSpacing.s16,
                        top = ShippopotamusSpacing.s12,
                        end = ShippopotamusSpacing.s4,
                        bottom = ShippopotamusSpacing.s8,
                    ),
        ) {
            ChatTurnErrorHeader(
                error = error,
                onDismiss = onDismiss,
            )
            val action = error.primaryAction
            if (action != null) {
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
                ChatTurnErrorActionRow(
                    action = action,
                    onAction = onAction,
                )
            }
        }
    }
}

@Composable
private fun ChatTurnErrorHeader(
    error: ChatTurnErrorUi,
    onDismiss: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = colors.error,
            modifier = Modifier.padding(top = ShippopotamusSpacing.s4).size(18.dp),
        )
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
        Column(modifier = Modifier.weight(1f).padding(top = ShippopotamusSpacing.s4)) {
            Text(
                text = error.title,
                style = typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
            Text(
                text = error.body,
                style = typography.bodySmall,
                color = colors.textMuted,
            )
            val correlationId = error.correlationId?.takeIf { it.isNotBlank() }
            if (correlationId != null) {
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
                SelectionContainer {
                    Text(
                        text = "Reference: $correlationId",
                        style = typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.textMuted,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s4))
        EnclaveIconButton(
            onClick = onDismiss,
            icon = Icons.Filled.Close,
            contentDescription = "Dismiss error",
            size = ShippopotamusComponentMetrics.minTouchTarget,
            iconTint = colors.textMuted,
        )
    }
}

@Composable
private fun ChatTurnErrorActionRow(
    action: ChatTurnErrorAction,
    onAction: (ChatTurnErrorAction) -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(end = ShippopotamusSpacing.s4),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Keep the compact pill visual inside EnclaveTextButton so M3 provides
        // Role.Button semantics, state layers, and the 48dp minimum touch target.
        EnclaveTextButton(onClick = { onAction(action) }) {
            Box(
                modifier =
                    Modifier
                        .clip(EnclaveThemeAccessor.shapes.pillShape)
                        .background(colors.accent)
                        .heightIn(min = ShippopotamusComponentMetrics.buttonHeight)
                        .padding(horizontal = ShippopotamusSpacing.s24, vertical = ShippopotamusSpacing.s8),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = action.label(),
                    style = EnclaveThemeAccessor.spec.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onAccent,
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Error surface light")
@Composable
private fun PreviewChatTurnErrorSurfaceLight() {
    EnclaveTheme(darkTheme = false) {
        ChatTurnErrorSurface(
            error =
                ChatTurnErrorUi(
                    id = "preview-light",
                    title = "Something went wrong",
                    body = "Retry your message. If it keeps happening, share the reference below.",
                    primaryAction = ChatTurnErrorAction.RETRY,
                    correlationId = "A7F3-92C1",
                ),
            onAction = {},
            onDismiss = {},
            modifier = Modifier.padding(ShippopotamusSpacing.s16),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0E11, name = "Error surface dark no action")
@Composable
private fun PreviewChatTurnErrorSurfaceDarkNoAction() {
    EnclaveTheme(darkTheme = true) {
        ChatTurnErrorSurface(
            error =
                ChatTurnErrorUi(
                    id = "preview-dark",
                    title = "This model is unavailable right now and the message wraps neatly across lines",
                    body = "Wait a moment or switch to a different model from the header picker.",
                    primaryAction = null,
                ),
            onAction = {},
            onDismiss = {},
            modifier = Modifier.padding(ShippopotamusSpacing.s16),
        )
    }
}
