package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Read-only dropdown field (ENC-793): the repeated
 * `ExposedDropdownMenuBox` + [EnclaveOutlinedTextField] + menu shape the
 * provider/configuration forms hand-rolled. The field shows
 * [selectedLabel]; the menu lists [options] rendered with [optionLabel];
 * selecting one invokes [onOptionSelected] and closes the menu. Expanded
 * state is internal, matching every migrated call site.
 *
 * [fieldModifier] is applied before the menu anchor and `fillMaxWidth`,
 * preserving each site's own field spacing (e.g. a top padding).
 * [anchorType] and [menuModifier] default to the values most sites
 * shipped (`PrimaryNotEditable`, the enclave menu surface); the memory
 * category picker passes its `PrimaryEditable` anchor and a plain menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> EnclaveDropdownField(
    label: String,
    selectedLabel: String,
    options: List<T>,
    onOptionSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionLabel: (T) -> String = { it.toString() },
    fieldModifier: Modifier = Modifier,
    placeholder: String? = null,
    anchorType: ExposedDropdownMenuAnchorType = ExposedDropdownMenuAnchorType.PrimaryNotEditable,
    menuModifier: Modifier = Modifier.enclaveMenuSurface(),
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier.fillMaxWidth(),
    ) {
        EnclaveOutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            placeholder =
                placeholder?.let { hint ->
                    { Text(hint) }
                },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier =
                fieldModifier
                    .menuAnchor(anchorType)
                    .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = menuModifier,
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = {
                        onOptionSelected(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDropdownFieldTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DropdownFieldSample()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDropdownFieldTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DropdownFieldSample()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDropdownFieldNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DropdownFieldSample()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDropdownFieldNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DropdownFieldSample()
    }
}

@Composable
private fun DropdownFieldSample() {
    Column(modifier = Modifier.padding(16.dp)) {
        EnclaveDropdownField(
            label = "API Provider",
            selectedLabel = "OpenAI",
            options = listOf("OpenAI", "xAI", "Google"),
            onOptionSelected = {},
            optionLabel = { it },
        )
    }
}
