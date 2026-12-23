package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
fun EnclaveThemeChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = enclaveBorderColor()
    val backgroundColor =
        if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface
        }
    val textColor =
        if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        }

    Box(
        modifier =
            modifier
                .defaultMinSize(minHeight = 52.dp)
                .enclaveSurfaceClipClickable(
                    enclaveSurfaceClipClickableArgs = EnclaveSurfaceClipClickableArgs(
                        onClick = onClick,
                        backgroundColor = backgroundColor,
                        borderColor = if (selected) MaterialTheme.colorScheme.primary else borderColor,
                        withShadow = !selected,
                    ),
                    shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner),
                ).padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = textColor,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveThemeChipPreview() {
    EnclaveTheme {
        EnclaveThemeChip(text = "System", selected = true, onClick = {})
    }
}
