package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveTokens

/**
 * Grouped settings surface on the Material 3 [Card] primitive (ENC-1069):
 * spec panel (medium) shape, borderless `surface` fill per UI_DESIGN_SPEC
 * §2; [outlined] draws the 1dp outline-role border (`outlineVariant`, the
 * bridge's `borderSubtle` tier) exactly as the former spec surface resolved
 * it. The former hard shadow drew only under the deleted Neo family, so the
 * filled card is shadowless as rendered today. The inner column keeps the
 * former full-width extent.
 */
@Composable
fun EnclavePanel(
    modifier: Modifier = Modifier,
    outlined: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = EnclaveThemeAccessor.shapes.panel,
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        border =
            if (outlined) {
                BorderStroke(
                    width = EnclaveThemeAccessor.surfacePolicy.outlinedBorderWidth,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            } else {
                null
            },
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** Stacks standalone neo rows/cards with consistent vertical spacing between sections. */
@Composable
fun EnclaveSettingsSection(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(EnclaveTokens.rowSpacing),
        content = content,
    )
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSettingsSectionPreview() {
    EnclaveTheme {
        EnclaveSettingsSection {
            EnclaveGroupDivider()
        }
    }
}
