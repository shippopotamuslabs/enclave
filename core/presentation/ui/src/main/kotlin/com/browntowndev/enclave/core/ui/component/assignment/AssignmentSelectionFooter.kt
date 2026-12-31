package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun AssignmentSelectionFooterRow(
    selection: AssignmentSelection?,
    onDismiss: () -> Unit,
    onSelect: (AssignmentSelection) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveSecondaryButton(
            text = "Cancel",
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
        )
        EnclavePrimaryButton(
            text = "Confirm",
            onClick = { selection?.let(onSelect) },
            enabled = selection != null,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Sheet-action failure shown inside the sheet (ENC-1311). */
@Composable
internal fun AssignmentSelectionErrorMessage(errorMessage: String?) {
    errorMessage?.let { message ->
        Text(
            text = message,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp),
        )
    }
}
