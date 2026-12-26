package com.browntowndev.enclave.feature.chat.components.error

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

enum class ChatTurnErrorAction(
    val label: String,
) {
    OPEN_SETTINGS("Open Settings"),
    PICK_ANOTHER_MODEL("Pick another model"),
    RETRY("Retry"),
    UPGRADE("Upgrade"),
}

data class ChatTurnErrorUi(
    val id: String,
    val title: String,
    val body: String,
    val primaryAction: ChatTurnErrorAction? = null,
    val correlationId: String? = null,
    val isPartialStream: Boolean = false,
)

/**
 * Single dismissible inline error surface tied to a failed chat turn (ENC-1113).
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
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = colors.surfaceRaised,
                    borderColor = colors.error.copy(alpha = 0.65f),
                    shape = EnclaveThemeAccessor.shapes.panel,
                ).padding(
                    start = ShippopotamusSpacing.s16,
                    top = ShippopotamusSpacing.s12,
                    end = ShippopotamusSpacing.s8,
                    bottom = ShippopotamusSpacing.s12,
                ),
    ) {
        ChatTurnErrorHeader(
            error = error,
            onDismiss = onDismiss,
        )
        val action = error.primaryAction
        if (action != null) {
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            ChatTurnErrorActionRow(
                action = action,
                onAction = onAction,
            )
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
            modifier = Modifier.padding(top = 2.dp).size(18.dp),
        )
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = error.title,
                style = typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = error.body,
                style = typography.bodySmall,
                color = colors.textMuted,
            )
            val correlationId = error.correlationId?.takeIf { it.isNotBlank() }
            if (correlationId != null) {
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
                Text(
                    text = "Ref: $correlationId",
                    style = typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = colors.textMuted,
                )
            }
        }
        EnclaveIconButton(
            onClick = onDismiss,
            icon = Icons.Filled.Close,
            contentDescription = "Dismiss error",
            size = 36.dp,
            iconTint = colors.textMuted,
            withShadow = false,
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
        modifier = Modifier.fillMaxWidth().padding(end = ShippopotamusSpacing.s8),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .clip(EnclaveThemeAccessor.shapes.pillShape)
                    .background(colors.accent)
                    .heightIn(min = 36.dp)
                    .clickable { onAction(action) }
                    .padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s8),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = action.label,
                style = EnclaveThemeAccessor.spec.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onAccent,
            )
        }
    }
}

/**
 * Compact status row shown under a user bubble when its turn failed (ENC-1113).
 * Keeps the user's message in place with an inline Retry affordance.
 */
@Composable
fun FailedTurnMessageStatus(
    label: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    Row(
        modifier = modifier.padding(top = ShippopotamusSpacing.s4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        Icon(
            imageVector = Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = colors.error,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = typography.bodySmall,
            color = colors.error,
        )
        Row(
            modifier =
                Modifier
                    .clip(EnclaveThemeAccessor.shapes.pillShape)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = ShippopotamusSpacing.s4, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "Retry",
                style = typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent,
            )
        }
    }
}
