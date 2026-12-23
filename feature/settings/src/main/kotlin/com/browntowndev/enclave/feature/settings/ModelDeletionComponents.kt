package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
fun ReassignmentView(
    modelTypes: List<ModelTypeUi>,
    reassignmentOptions: List<ReassignmentOptionUi>,
    onConfirm: (String?, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedOption by remember { mutableStateOf<ReassignmentOptionUi?>(null) }

    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = "Reassignment Required",
            onDismiss = onDismiss,
        )

        val typesList = modelTypes.joinToString { it.displayLabel }
        Text(
            text = reassignmentBodyText(typesList, reassignmentOptions.isNotEmpty()),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.padding(bottom = 16.dp),
        )

        if (reassignmentOptions.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
            ) {
                items(reassignmentOptions, key = { option ->
                    "${option.configId}|${option.mediaProviderId}|${option.displayName}"
                }, contentType = { "reassignment_option" }) { option ->
                    EnclaveSelectionCard(
                        title = option.displayName,
                        isSelected = selectedOption == option,
                        onClick = { selectedOption = option },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        EnclavePrimaryButton(
            text = "Delete & Reassign",
            enabled = selectedOption != null,
            onClick = {
                selectedOption?.let { opt ->
                    val (localId, apiId, mediaId) = reassignmentConfirmIds(opt)
                    onConfirm(localId, apiId, mediaId)
                }
            },
        )

        Spacer(modifier = Modifier.height(8.dp))

        EnclaveSecondaryButton(
            text = "Cancel",
            onClick = onDismiss,
        )
    }
}

private fun reassignmentBodyText(
    typesList: String,
    hasOptions: Boolean,
): String =
    if (hasOptions) {
        "The following slot(s) are using this model as default: $typesList. " +
            "Please select a replacement config first."
    } else {
        "The following slot(s) are using this model as default: $typesList. " +
            "No compatible models exist."
    }

private fun reassignmentConfirmIds(option: ReassignmentOptionUi): Triple<String?, String?, String?> =
    Triple(
        if (option.source == ModelSourceUi.ON_DEVICE) option.configId else null,
        if (isApiConfigOption(option)) option.configId else null,
        option.mediaProviderId,
    )

private fun isApiConfigOption(option: ReassignmentOptionUi): Boolean =
    option.source == ModelSourceUi.API && option.mediaProviderId == null

@Composable
fun DeleteConfirmationDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            EnclaveTextButton(text = confirmLabel, onClick = onConfirm)
        },
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
    )
}
