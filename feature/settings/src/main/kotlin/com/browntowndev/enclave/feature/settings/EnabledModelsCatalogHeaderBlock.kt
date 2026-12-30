package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal const val ENABLED_MODELS_MEDIA_PARTNER_LINE = "Runs on Fal.ai · image, video and speech models"
internal const val ENABLED_MODELS_TRENDING_CLOUD_CAPTION = "Cached · Weekly OpenRouter"
internal const val ENABLED_MODELS_TRENDING_MEDIA_CAPTION = "Cached · Fal Explore order"
internal const val ENABLED_MODELS_PINNED_CAPTION = "Pinned from your list"

private val REFRESH_TARGET_SIZE = 48.dp

@Composable
internal fun EnabledModelsCatalogHeaderBlock(
    headerLabel: String?,
    partnerLine: String?,
    blockedMessage: String?,
    onRefreshClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (listOf(headerLabel, partnerLine, blockedMessage, onRefreshClick).all { it == null }) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
    ) {
        if (headerLabel != null || onRefreshClick != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = headerLabel.orEmpty(),
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                onRefreshClick?.let { onRefresh ->
                    EnclaveIconButton(
                        onClick = onRefresh,
                        icon = Icons.Default.Refresh,
                        contentDescription = "Refresh models",
                        size = REFRESH_TARGET_SIZE,
                    )
                }
            }
        }
        partnerLine?.let { line ->
            Text(
                text = line,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        blockedMessage?.let { message ->
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
    }
}
