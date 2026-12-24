package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Read-only dropdown field (ENC-793): the repeated
 * `ExposedDropdownMenuBox` + [EnclaveOutlinedTextField] + menu shape the
 * provider/configuration forms hand-rolled. The field shows the
 * [selectedOption] rendered with [optionLabel] (or [placeholder] when
 * nothing is selected); the menu lists [options]; selecting one invokes
 * [onOptionSelected] and closes the menu. Expanded state is internal,
 * matching every migrated call site.
 *
 * [modifier] applies to the dropdown box root; the sites that shipped a
 * top-padded field pass that padding here (visually identical on the
 * box). [plainMenu] is the memory category picker's variant: a
 * `PrimaryEditable` anchor with the plain Material menu chrome; every
 * other site uses the default `PrimaryNotEditable` anchor and the
 * spec-fed menu chrome.
 *
 * Menu chrome (ENC-1070): the menu renders on the M3
 * [ExposedDropdownMenu] primitive with its elevation defaults. The
 * default variant feeds the spec roles through the primitive — the
 * `surfaceRaised` fill the former `enclaveMenuSurface` node drew and
 * the spec small (menus/chips) shape — so the fill is unchanged and
 * the corner tightens from the node's panel radius to the menu role.
 * The [plainMenu] variant keeps the unmodified Material menu defaults
 * it shipped with.
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> EnclaveDropdownField(
    label: String,
    selectedOption: T?,
    options: List<T>,
    onOptionSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionLabel: (T) -> String = { it.toString() },
    placeholder: String? = null,
    plainMenu: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }

    val variant =
        when (plainMenu) {
            true ->
                DropdownMenuVariant(
                    anchorType = ExposedDropdownMenuAnchorType.PrimaryEditable,
                    menuShape = MenuDefaults.shape,
                    menuContainerColor = MenuDefaults.containerColor,
                )
            false ->
                DropdownMenuVariant(
                    anchorType = ExposedDropdownMenuAnchorType.PrimaryNotEditable,
                    menuShape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner),
                    menuContainerColor = EnclaveThemeAccessor.colors.surfaceRaised,
                )
        }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier.fillMaxWidth(),
    ) {
        EnclaveOutlinedTextField(
            value = selectedOption?.let(optionLabel) ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            placeholder =
                placeholder?.let { hint ->
                    { Text(hint) }
                },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier =
                Modifier
                    .menuAnchor(variant.anchorType)
                    .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = variant.menuShape,
            containerColor = variant.menuContainerColor,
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

private data class DropdownMenuVariant(
    val anchorType: ExposedDropdownMenuAnchorType,
    val menuShape: Shape,
    val menuContainerColor: Color,
)

@Preview(showBackground = true)
@Composable
private fun EnclaveDropdownFieldTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DropdownFieldSample()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDropdownFieldTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DropdownFieldSample()
    }
}

@Composable
private fun DropdownFieldSample() {
    Column(modifier = Modifier.padding(16.dp)) {
        EnclaveDropdownField(
            label = "API Provider",
            selectedOption = "OpenAI",
            options = listOf("OpenAI", "xAI", "Google"),
            onOptionSelected = {},
            optionLabel = { it },
        )
    }
}
