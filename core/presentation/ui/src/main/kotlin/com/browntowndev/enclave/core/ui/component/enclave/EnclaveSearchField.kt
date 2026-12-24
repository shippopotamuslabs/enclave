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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Search field on [OutlinedTextField] inside an [EnclaveSurface]
 * container (ENC-1070): the surface draws the `surface` fill and the
 * 1dp `borderStrong` outline (`outlined = true`) in the spec panel
 * shape. The border is static (the field's own border stays
 * transparent), so focus adds no border emphasis, as before. [shape]
 * is the single source for both the visible container shape and the
 * text field's own (transparent) border shape; it defaults to the
 * spec panel shape.
 */
@Composable
fun EnclaveSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
) {
    val borderColor = enclaveBorderColor()
    val backgroundColor = MaterialTheme.colorScheme.surface

    EnclaveSurface(
        modifier =
            modifier
                .fillMaxWidth()
                .height(48.dp),
        shape = shape,
        color = backgroundColor,
        borderColor = borderColor,
        outlined = true,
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
