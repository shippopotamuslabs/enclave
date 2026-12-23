package com.browntowndev.enclave.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveActionRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDisabledActionTooltip
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.rememberEnclaveDisabledClick
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun SelectedFileChip(
    visible: Boolean,
    fileName: String?,
    onClearFile: () -> Unit,
) {
    AnimatedVisibility(visible = visible) {
        Row(
            modifier =
                Modifier
                    .padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceSunken,
                        borderColor = enclaveBorderColor(),
                        withShadow = false,
                        shape = EnclaveThemeAccessor.shapes.panel,
                    ).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.AttachFile,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = fileName.orEmpty(),
                style = EnclaveThemeAccessor.spec.typography.labelMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Remove file",
                modifier =
                    Modifier
                        .size(16.dp)
                        .clickable { onClearFile() },
                tint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentMenuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    disabledReason: String? = null,
) {
    EnclaveDisabledActionTooltip(
        enabled = enabled,
        disabledReason = disabledReason,
    ) {
        val handleClick = rememberEnclaveDisabledClick(enabled = enabled, onEnabledClick = onClick)
        EnclaveActionRow(
            title = label,
            icon = icon,
            enabled = enabled,
            onClick = handleClick,
        )
    }
}
