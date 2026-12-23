package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveTokens

/**
 * Labeled media action on the Material 3 [FilledIconButton] primitive
 * (ENC-1062): the filled tile keeps the former surface-variant container
 * (error-tinted while [isDestructive]), spec panel shape, and tint rules —
 * `onSurface` at rest, `error` destructive, 38% alpha `onSurface` while
 * disabled — with the optional label below. Only the tile is interactive;
 * the label no longer shares the former whole-column click area.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveMediaActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    showLabel: Boolean = true,
) {
    val tint =
        when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            isDestructive -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        }
    val background =
        if (isDestructive) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 2.dp),
    ) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(EnclaveTokens.iconButtonSize),
            enabled = enabled,
            shape = EnclaveThemeAccessor.shapes.panel,
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = background,
                    contentColor = tint,
                    disabledContainerColor = background,
                    disabledContentColor = tint,
                ),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
            )
        }
        if (showLabel) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
            )
        }
    }
}
