package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Shared scaffold for CAC cards (ENC-814): EnclavePanel with s16 padding and
 * a semibold title row, so the panel/title convention lives in one place.
 */
@Composable
internal fun CacCardPanel(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    EnclavePanel(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = EnclaveThemeAccessor.colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
                }
                Text(
                    text = title,
                    style = EnclaveThemeAccessor.spec.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            }
            content()
        }
    }
}
