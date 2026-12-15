package com.browntowndev.enclave.core.ui.component.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferKind
import com.browntowndev.enclave.domain.util.formatBytes

/** Presentation offer kind for in-feature optional-pack download/repair cards (ENC-862). */
enum class InFeaturePackOfferKindUi {
    OFFER_DOWNLOAD,
    REPAIR_PACK,
}

@Immutable
data class InFeatureOptionalPackPromptUi(
    val packId: String,
    val displayName: String,
    val formattedSize: String,
    val kind: InFeaturePackOfferKindUi,
    val isDownloadInProgress: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class InFeatureOptionalPackActions(
    val onDownload: () -> Unit = {},
    val onDecline: () -> Unit = {},
    val onRepair: () -> Unit = {},
    val onUnassign: () -> Unit = {},
)

fun InFeatureOptionalPackPrompt.toUi(): InFeatureOptionalPackPromptUi =
    InFeatureOptionalPackPromptUi(
        packId = packId,
        displayName = displayName,
        formattedSize = formatBytes(totalBytes),
        kind =
            when (kind) {
                InFeaturePackOfferKind.OFFER_DOWNLOAD -> InFeaturePackOfferKindUi.OFFER_DOWNLOAD
                InFeaturePackOfferKind.REPAIR_PACK -> InFeaturePackOfferKindUi.REPAIR_PACK
            },
        isDownloadInProgress = isDownloadInProgress,
        errorMessage = errorMessage,
    )

/**
 * Reusable calm inline card for in-feature optional-pack download offers and broken-pack repair
 * in Chat and Studio (ENC-862).
 */
@Composable
fun InFeatureOptionalPackCard(
    prompt: InFeatureOptionalPackPromptUi,
    onDownload: () -> Unit,
    onDecline: () -> Unit,
    onRepair: () -> Unit,
    onUnassign: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRepair = prompt.kind == InFeaturePackOfferKindUi.REPAIR_PACK
    val title =
        if (isRepair) {
            "${prompt.displayName} needs repair"
        } else {
            "Download ${prompt.displayName}"
        }
    val body =
        if (isRepair) {
            prompt.errorMessage
                ?: "Files for ${prompt.displayName} are missing or failed verification. " +
                    "Delete partial files and re-download, or unassign this slot."
        } else {
            "${prompt.displayName} (${prompt.formattedSize}) can be downloaded now, " +
                "or skip to configure later in Settings."
        }
    val icon = if (isRepair) Icons.Default.Build else Icons.Default.CloudDownload
    val tint = if (isRepair) EnclaveThemeAccessor.colors.error else EnclaveThemeAccessor.colors.accent

    EnclavePanel(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
                Text(
                    text = title,
                    style = EnclaveThemeAccessor.spec.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            }
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            Text(
                text = body,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            if (prompt.isDownloadInProgress) {
                Text(
                    text = if (isRepair) "Re-downloading in background..." else "Downloading in background...",
                    style = EnclaveThemeAccessor.spec.typography.labelLarge,
                    color = EnclaveThemeAccessor.colors.accent,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isRepair) {
                        EnclaveTextButton(text = "Unassign", onClick = onUnassign)
                        EnclavePrimaryButton(text = "Repair", onClick = onRepair)
                    } else {
                        EnclaveTextButton(text = "Skip", onClick = onDecline)
                        EnclavePrimaryButton(text = "Download", onClick = onDownload)
                    }
                }
            }
        }
    }
}
