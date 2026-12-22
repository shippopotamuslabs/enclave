package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclavePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    backgroundColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    withShadow: Boolean? = null,
) {
    val borderColor = enclaveBorderColor()
    val shadow = withShadow ?: enabled
    val actualBg = if (enabled) backgroundColor else MaterialTheme.colorScheme.surfaceVariant
    val actualContent = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant
    val press = rememberEnclaveButtonPressState()
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .enclaveButtonPress(
                    enclaveButtonPressArgs = EnclaveButtonPressArgs(
                        press = press,
                        backgroundColor = actualBg,
                        borderColor = borderColor,
                        withShadow = shadow,
                        shadowColor = enclaveShadowColor(),
                        shadowOffset = enclaveButtonShadowOffset(),
                        enabled = enabled,
                        onClick = onClick,
                    ),
                ).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = actualContent,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = actualContent,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclavePrimaryButtonPreview() {
    EnclaveTheme {
        EnclavePrimaryButton(
            text = "Add Provider",
            onClick = {},
            icon = Icons.Default.Add,
        )
    }
}
