package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCheckbox
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SkipOptionalPackBottomSheet(
    sheet: SkipOptionalPackSheetUi,
    onRememberChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        SkipOptionalPackSheetContent(
            sheet = sheet,
            onRememberChange = onRememberChange,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
        )
    }
}

@Composable
internal fun SkipOptionalPackSheetContent(
    sheet: SkipOptionalPackSheetUi,
    onRememberChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Skip file?",
            style = EnclaveThemeAccessor.spec.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Text(
            text =
                if (sheet.isDownloading) {
                    "Cancel downloading ${sheet.displayName}? You can download it later in Settings."
                } else {
                    "Skip downloading ${sheet.displayName}? You can always download it later in Settings."
                },
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = sheet.rememberDecision,
                        onValueChange = onRememberChange,
                        role = Role.Checkbox,
                    ).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EnclaveCheckbox(
                checked = sheet.rememberDecision,
                onCheckedChange = null,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Remember my decision",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SkipSheetButtons(onDismiss = onDismiss, onConfirm = onConfirm)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SkipSheetButtons(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    EnclaveSecondaryButton(
        text = "Cancel",
        onClick = onDismiss,
        modifier = Modifier.weight(1f),
    )
    EnclavePrimaryButton(
        text = "Skip",
        onClick = onConfirm,
        modifier = Modifier.weight(1f),
    )
}
