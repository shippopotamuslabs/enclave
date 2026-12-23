package com.browntowndev.enclave.feature.chat.artifactexport

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconTile
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor


@Composable
internal fun WizardSelectableCard(
    wizardSelectableCardArgs: WizardSelectableCardArgs,
) {
    val borderColor =
        if (wizardSelectableCardArgs.selected) {
            EnclaveThemeAccessor.colors.accent
        } else {
            enclaveBorderColor()
        }
    val containerColor =
        if (wizardSelectableCardArgs.selected) {
            EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.35f)
        } else {
            EnclaveThemeAccessor.colors.surfaceRaised
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = containerColor,
                    borderColor = borderColor,
                    withShadow = false,
                ).clickable(enabled = wizardSelectableCardArgs.enabled, onClick = wizardSelectableCardArgs.onClick)
                .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnclaveIconTile(
            icon = wizardSelectableCardArgs.icon,
            contentDescription = null,
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = wizardSelectableCardArgs.title,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Text(
                text = wizardSelectableCardArgs.subtitle,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        WizardCardTrailingIcon(
            selected = wizardSelectableCardArgs.selected,
            showNavigationChevron = wizardSelectableCardArgs.showNavigationChevron,
        )
    }
}

@Composable
private fun RowScope.WizardCardTrailingIcon(
    selected: Boolean,
    showNavigationChevron: Boolean,
) {
    when {
        selected -> {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.accent,
                modifier = Modifier.size(24.dp),
            )
        }
        showNavigationChevron -> {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted.copy(alpha = 0.45f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
