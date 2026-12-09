package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * Grouped settings surface driven by the spec surface policy (ENC-39):
 * borderless tonal surface under Tonal unless [outlined]; bordered with the
 * hard shadow under Neo, exactly as before.
 */
@Composable
fun EnclavePanel(
    modifier: Modifier = Modifier,
    outlined: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = MaterialTheme.colorScheme.surface,
                    withShadow = true,
                    shadowColor = enclaveShadowColor(),
                    shadowOffset = enclaveButtonShadowOffset(),
                    outlined = outlined,
                ),
        content = content,
    )
}

/** Stacks standalone neo rows/cards with consistent vertical spacing between sections. */
@Composable
fun EnclaveSettingsSection(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(EnclaveNeoTokens.rowSpacing),
        content = content,
    )
}

@Composable
fun EnclaveGroupDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
        thickness = 1.dp,
    )
}

@Suppress("UnusedPrivateMember")
@Preview(showBackground = true)
@Composable
private fun EnclaveSettingsSectionPreview() {
    EnclaveTheme {
        EnclaveSettingsSection {
            EnclaveGroupDivider()
        }
    }
}
