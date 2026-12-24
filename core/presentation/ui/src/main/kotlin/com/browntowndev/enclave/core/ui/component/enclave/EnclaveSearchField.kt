package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Search field on [OutlinedTextField] inside an M3 [Surface] container
 * (ENC-1070): the former `enclaveSurface` node is dropped from the
 * container chain. The surface reproduces exactly what the node drew
 * under Tonal — the `surface` fill and the 1dp `borderStrong` outline
 * (the node's `outlined = true` resolution) — in the spec panel shape
 * the node resolved. The border is static (the node drew it in both
 * focused and unfocused states; the field's own border stays
 * transparent), so focus adds no border emphasis, as before. [shape]
 * keeps driving the text field's own (transparent) border shape,
 * unchanged from the shipped component.
 */
@Composable
fun EnclaveSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.extraSmall,
) {
    val borderColor = enclaveBorderColor()
    val backgroundColor = MaterialTheme.colorScheme.surface

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .height(48.dp),
        shape = EnclaveThemeAccessor.shapes.panel,
        color = backgroundColor,
        border =
            enclaveOutlinedBorder(
                outlined = true,
                color = borderColor,
            ),
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxSize(),
            shape = shape,
            singleLine = true,
            maxLines = 1,
            textStyle = MaterialTheme.typography.bodyMedium,
            placeholder = {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            trailingIcon = {
                SearchFieldClearIcon(
                    showClear = value.isNotEmpty(),
                    onClear = { onValueChange("") },
                )
            },
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                ),
        )
    }
}

@Composable
private fun SearchFieldClearIcon(
    showClear: Boolean,
    onClear: () -> Unit,
) {
    if (showClear) {
        IconButton(onClick = onClear) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Clear search",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSearchFieldPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveSearchField(
            value = "",
            onValueChange = {},
            placeholder = "Search Enclave History",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
