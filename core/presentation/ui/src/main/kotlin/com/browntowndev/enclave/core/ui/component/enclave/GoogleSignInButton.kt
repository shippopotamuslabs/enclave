package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.R
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Google-brand-compliant "Sign in with Google" button.
 *
 * Uses Google's specified background colors (#FFFFFF light / #131314 dark) and the
 * official multicolour "G" logo on the Material 3 [Button] primitive
 * (ENC-1062), fed through [ButtonDefaults.buttonColors] so the brand fills
 * render unchanged in both modes (enabled and disabled alike). The former
 * panel shape, 48dp minimum height, and 12dp content padding carry over;
 * the Tonal filled treatment is borderless and shadowless, matching the
 * shipped rendering.
 */
@Composable
fun GoogleSignInButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    text: String = "Sign in with Google",
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val backgroundColor = if (isDark) Color(0xFF131314) else Color(0xFFFFFFFF)
    val textColor = if (isDark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F)

    Button(
        onClick = onClick,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        enabled = enabled,
        shape = EnclaveThemeAccessor.shapes.panel,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = backgroundColor,
                contentColor = textColor,
                disabledContainerColor = backgroundColor,
                disabledContentColor = textColor,
            ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_google),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = textColor,
        )
    }
}
