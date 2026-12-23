package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDisabledActionTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconTile
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveMediaActionButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.rememberEnclaveDisabledClick
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun FullscreenMediaSheetLeadingIcon(
    icon: ImageVector,
    contentDescription: String?,
    isDestructive: Boolean,
    modifier: Modifier = Modifier,
) {
    val spec = EnclaveThemeAccessor.spec
    if (isDestructive) {
        Box(
            modifier =
                modifier
                    .size(EnclaveThemeAccessor.iconTileSize)
                    .enclaveSurface(
                        backgroundColor = spec.colors.error,
                        borderColor = enclaveBorderColor(),
                        withShadow = false,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = spec.colors.onError,
            )
        }
    } else {
        EnclaveIconTile(
            icon = icon,
            contentDescription = contentDescription,
            modifier = modifier,
        )
    }
}

@Composable
fun FullscreenMediaActionButton(
    action: FullscreenMediaAction,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    EnclaveDisabledActionTooltip(
        enabled = action.enabled,
        disabledReason = action.disabledTooltip,
        modifier = modifier,
    ) {
        val handleClick = rememberEnclaveDisabledClick(enabled = action.enabled, onEnabledClick = action.onClick)
        EnclaveMediaActionButton(
            icon = action.icon,
            label = action.label,
            onClick = handleClick,
            enabled = action.enabled,
            isDestructive = action.isDestructive,
            showLabel = showLabel,
        )
    }
}
