package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Toggle row on the Material 3 [Card] container (ENC-1069): spec panel
 * (medium) shape, borderless `surface` fill, and the former 16dp/14dp
 * padding preserved. The whole row carries `toggleable(Role.Switch)`
 * semantics — one merged toggle target for the row — and the embedded
 * [EnclaveSwitch] renders with a null handler, so a tap on the switch
 * toggles through the row exactly once (never double-toggles). Disabled
 * gates the row toggle and dims the switch, as before.
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    switchTestTag: String? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = EnclaveThemeAccessor.shapes.panel,
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = checked,
                        onValueChange = onCheckedChange,
                        enabled = enabled,
                        role = Role.Switch,
                        interactionSource = remember { MutableInteractionSource() },
                    ).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                EnclaveIconTile(icon = icon, contentDescription = null)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            EnclaveSwitch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                modifier = toggleSwitchModifier(switchTestTag, enabled),
            )
        }
    }
}

/**
 * Switch modifier for the merged row toggle: the caller's test tag plus,
 * while disabled, an explicit disabled marker — a null-handler switch
 * carries no toggleable semantics, hence none; the row toggleable carries
 * the disabled state merged, this keeps the switch node itself reporting
 * disabled as it did when it owned the toggle.
 */
private fun toggleSwitchModifier(switchTestTag: String?, enabled: Boolean): Modifier {
    var result =
        (if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier)
            // The null-handler switch has no toggleable to enforce the 48dp
            // minimum-interactive layout height it carried when it owned the
            // toggle; without this the row loses 16dp of height.
            .heightIn(min = 48.dp)
    if (!enabled) {
        result = result.semantics { disabled() }
    }
    return result
}

@Preview(showBackground = true)
@Composable
private fun EnclaveToggleRowPreview() {
    EnclaveTheme {
        EnclaveToggleRow(
            title = "Haptic Response",
            checked = true,
            onCheckedChange = {},
            icon = Icons.Default.Vibration,
        )
    }
}
