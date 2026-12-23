package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Shared custom-headers editor body (extracted from Settings'
 * ByokCustomHeadersScreen): the header rows plus Done, without any host
 * chrome. Hosts provide their own back header and top clearance
 * ([topPadding]); Settings keeps its glass scaffold around this body.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun ColumnScope.ByokCustomHeadersEditor(
    headers: List<CustomHeaderUi>,
    topPadding: Dp,
    onDone: () -> Unit,
    onAddHeader: () -> Unit,
    onDeleteHeader: (Int) -> Unit,
    onHeaderChange: (Int, CustomHeaderUi) -> Unit,
) {
    val isDoneEnabled = headers.all { it.key.isNotBlank() && it.value.isNotBlank() }
    val spec = EnclaveThemeAccessor.spec

    if (headers.isEmpty()) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = topPadding),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "No custom headers configured",
                style = spec.typography.bodyMedium,
                color = spec.colors.textMuted,
            )
            EnclavePrimaryButton(
                text = "Add First Header",
                onClick = onAddHeader,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    } else {
        LazyColumn(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = topPadding + 16.dp, bottom = 16.dp),
        ) {
            itemsIndexed(headers, key = { _, header -> header.id }, contentType = { _, _ -> "custom_header_row" }) { index, header ->
                CustomHeaderRow(
                    header = header,
                    onHeaderChange = { onHeaderChange(index, it) },
                    onDelete = { onDeleteHeader(index) },
                )
            }
        }

        EnclavePrimaryButton(
            text = "Done",
            onClick = onDone,
            enabled = isDoneEnabled,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(vertical = 16.dp),
        )
    }
}

@Composable
fun CustomHeaderRow(
    header: CustomHeaderUi,
    onHeaderChange: (CustomHeaderUi) -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EnclaveOutlinedTextField(
            value = header.key,
            onValueChange = { onHeaderChange(header.copy(key = it)) },
            label = { Text("Name") },
            modifier = Modifier.weight(1f),
            singleLine = true,
            keyboardOptions =
                androidx.compose.foundation.text
                    .KeyboardOptions(imeAction = ImeAction.Next),
        )
        EnclaveOutlinedTextField(
            value = header.value,
            onValueChange = { onHeaderChange(header.copy(value = it)) },
            label = { Text("Value") },
            modifier = Modifier.weight(1.5f),
            singleLine = true,
            keyboardOptions =
                androidx.compose.foundation.text
                    .KeyboardOptions(imeAction = ImeAction.Done),
        )
        EnclaveIconButton(
            onClick = onDelete,
            icon = Icons.Default.Delete,
            contentDescription = "Delete header",
            iconTint = EnclaveThemeAccessor.colors.error,
        )
    }
}
