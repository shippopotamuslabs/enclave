package com.browntowndev.enclave.feature.chat.components.error

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction

/**
 * Compact status row shown under a user bubble or partial response when its turn failed.
 * Keeps the user's message in place with an inline Retry affordance.
 */
@Composable
fun FailedTurnMessageStatus(
    label: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    Row(
        modifier = modifier,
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
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onRetry != null) {
            Row(
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .clip(EnclaveThemeAccessor.shapes.pillShape)
                        .clickable(role = Role.Button, onClick = onRetry)
                        .padding(horizontal = ShippopotamusSpacing.s8, vertical = ShippopotamusSpacing.s4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = ChatTurnErrorAction.RETRY.label(),
                    style = typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Failed turn status light")
@Composable
private fun PreviewFailedTurnMessageStatusLight() {
    EnclaveTheme(darkTheme = false) {
        FailedTurnMessageStatus(
            label = "Not sent",
            onRetry = {},
            modifier = Modifier.padding(horizontal = ShippopotamusSpacing.s16),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0E11, name = "Failed turn status dark")
@Composable
private fun PreviewFailedTurnMessageStatusDark() {
    EnclaveTheme(darkTheme = true) {
        FailedTurnMessageStatus(
            label = "Response stopped early",
            onRetry = {},
            modifier = Modifier.padding(horizontal = ShippopotamusSpacing.s16),
        )
    }
}
