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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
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
/**
 * Single screen-level slot for in-feature optional-pack cards (ENC-862).
 *
 * Renders whichever prompt kind is active (download offer or repair) with the shared overlay
 * padding used above the message list and studio gallery.
 */
@Composable
fun InFeatureOptionalPackSlot(
    prompt: InFeatureOptionalPackPromptUi?,
    actions: InFeatureOptionalPackActions,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
) {
    val currentPrompt = prompt ?: return
    InFeatureOptionalPackCard(
        prompt = currentPrompt,
        onDownload = actions.onDownload,
        onDecline = actions.onDecline,
        onRepair = actions.onRepair,
        onUnassign = actions.onUnassign,
        modifier =
            modifier.padding(
                top = topPadding + ShippopotamusSpacing.s12,
                start = ShippopotamusSpacing.s16,
                end = ShippopotamusSpacing.s16,
            ),
    )
}

private fun optionalPackTitle(
    prompt: InFeatureOptionalPackPromptUi,
    isRepair: Boolean,
): String =
    if (isRepair) {
        "${prompt.displayName} needs repair"
    } else {
        "Download ${prompt.displayName}"
    }

private fun optionalPackBody(
    prompt: InFeatureOptionalPackPromptUi,
    isRepair: Boolean,
): String =
    if (isRepair) {
        prompt.errorMessage
            ?: "Files for ${prompt.displayName} are missing or failed verification. " +
                "Delete partial files and re-download, or unassign this slot."
    } else {
        "${prompt.displayName} (${prompt.formattedSize}) can be downloaded now, " +
            "or skip to configure later in Settings."
    }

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
                    text = optionalPackTitle(prompt, isRepair),
                    style = EnclaveThemeAccessor.spec.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            }
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            Text(
                text = optionalPackBody(prompt, isRepair),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            OptionalPackCardFooter(
                optionalPackCardFooterArgs = OptionalPackCardFooterArgs(
                    prompt = prompt,
                    isRepair = isRepair,
                    onDownload = onDownload,
                    onDecline = onDecline,
                    onRepair = onRepair,
                    onUnassign = onUnassign,
                ),
            )
        }
    }
}

private data class OptionalPackCardFooterArgs(
    val prompt: InFeatureOptionalPackPromptUi,
    val isRepair: Boolean,
    val onDownload: () -> Unit,
    val onDecline: () -> Unit,
    val onRepair: () -> Unit,
    val onUnassign: () -> Unit,
)

@Composable
private fun OptionalPackCardFooter(
    optionalPackCardFooterArgs: OptionalPackCardFooterArgs,
) {
    if (optionalPackCardFooterArgs.prompt.isDownloadInProgress) {
        Text(
            text = if (optionalPackCardFooterArgs.isRepair) "Re-downloading in background..." else "Downloading in background...",
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            color = EnclaveThemeAccessor.colors.accent,
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (optionalPackCardFooterArgs.isRepair) {
                EnclaveTextButton(text = "Unassign", onClick = optionalPackCardFooterArgs.onUnassign)
                EnclavePrimaryButton(text = "Repair", onClick = optionalPackCardFooterArgs.onRepair)
            } else {
                EnclaveTextButton(text = "Skip", onClick = optionalPackCardFooterArgs.onDecline)
                EnclavePrimaryButton(text = "Download", onClick = optionalPackCardFooterArgs.onDownload)
            }
        }
    }
}

@Composable
internal fun InFeatureOptionalPackCardPreviewSample() {
    Column(
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        InFeatureOptionalPackCard(
            prompt =
                InFeatureOptionalPackPromptUi(
                    packId = "sdxl-t2i",
                    displayName = "Stable Diffusion XL (NPU)",
                    formattedSize = "3.3 GB",
                    kind = InFeaturePackOfferKindUi.OFFER_DOWNLOAD,
                ),
            onDownload = {},
            onDecline = {},
            onRepair = {},
            onUnassign = {},
        )
        InFeatureOptionalPackCard(
            prompt =
                InFeatureOptionalPackPromptUi(
                    packId = "sdxl-t2i",
                    displayName = "Stable Diffusion XL (NPU)",
                    formattedSize = "3.3 GB",
                    kind = InFeaturePackOfferKindUi.OFFER_DOWNLOAD,
                    isDownloadInProgress = true,
                ),
            onDownload = {},
            onDecline = {},
            onRepair = {},
            onUnassign = {},
        )
        InFeatureOptionalPackCard(
            prompt =
                InFeatureOptionalPackPromptUi(
                    packId = "asset:gemma-4.litertlm",
                    displayName = "Gemma 4 E4B",
                    formattedSize = "3.2 GB",
                    kind = InFeaturePackOfferKindUi.REPAIR_PACK,
                    errorMessage = "SHA-256 verification failed on disk.",
                ),
            onDownload = {},
            onDecline = {},
            onRepair = {},
            onUnassign = {},
        )
    }
}

@Preview(name = "Tonal Light", showBackground = true)
@Composable
private fun InFeatureOptionalPackCardTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

@Preview(name = "Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
private fun InFeatureOptionalPackCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

@Preview(name = "Neo Light", showBackground = true)
@Composable
private fun InFeatureOptionalPackCardNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

@Preview(name = "Neo Dark", showBackground = true, backgroundColor = 0xFF141118)
@Composable
private fun InFeatureOptionalPackCardNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        InFeatureOptionalPackCardPreviewSample()
    }
}
