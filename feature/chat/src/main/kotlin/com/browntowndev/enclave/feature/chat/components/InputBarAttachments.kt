package com.browntowndev.enclave.feature.chat.components

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.InsertPhoto
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.UniversalImageAttachment
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveActionRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDisabledActionTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.rememberEnclaveDisabledClick
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.delegates.SpeechNoticeState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentSheetContent(
    inputBarSheetHostArgs: InputBarSheetHostArgs,
) {
    val visible = inputBarSheetHostArgs.showAttachmentSheet
    if (!visible) return
    val onDismiss = { inputBarSheetHostArgs.onShowAttachmentSheetChange(false) }
    val onImageAttachClick =
        {
            inputBarSheetHostArgs.onShowAttachmentSheetChange(false)
            inputBarSheetHostArgs.onImageAttach()
        }
    val onFileAttachClick =
        {
            inputBarSheetHostArgs.onShowAttachmentSheetChange(false)
            inputBarSheetHostArgs.onFileAttach()
        }
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = inputBarSheetHostArgs.sheetState,
    ) {
        EnclaveSheetHeader(
            title = "Attach",
            onDismiss = onDismiss,
        )
        Spacer(modifier = Modifier.height(8.dp))
        AttachmentMenuItem(
            icon = Icons.Default.InsertPhoto,
            label = "Attach Photo",
            onClick = onImageAttachClick,
            enabled = inputBarSheetHostArgs.canAttachPhoto,
            disabledReason = inputBarSheetHostArgs.photoAttachmentDisabledReason,
        )
        Spacer(modifier = Modifier.height(8.dp))
        AttachmentMenuItem(
            icon = Icons.Default.AttachFile,
            label = "Attach File",
            onClick = onFileAttachClick,
        )
    }
}

internal data class InputBarAttachmentContentArgs(
    val isSpeechIdle: Boolean,
    val dictationNotices: SpeechNoticeState,
    val selectedImageUris: List<String>,
    val selectedFileName: String?,
    val onUndoDictationCleanup: () -> Unit,
    val onClearImage: (String) -> Unit,
    val onClearFile: () -> Unit,
)

@Composable
internal fun InputBarAttachmentContent(
    inputBarAttachmentContentArgs: InputBarAttachmentContentArgs,
) {
    // ENC-1157: one-tap undo back to the raw transcript after a
    // dictation cleanup changed the inserted text.
    DictationNoticeChip(
        visible = inputBarAttachmentContentArgs.dictationNotices.canUndoCleanup && inputBarAttachmentContentArgs.isSpeechIdle,
        text = "Dictation cleaned up",
        testTag = "undo_dictation_cleanup",
        actionLabel = "Undo",
        onAction = inputBarAttachmentContentArgs.onUndoDictationCleanup,
    )
    DictationNoticeChip(
        visible = inputBarAttachmentContentArgs.dictationNotices.cloudFallbackUsed && inputBarAttachmentContentArgs.isSpeechIdle,
        text = "Cloud unavailable. Transcribed on device.",
        testTag = "cloud_fallback_notice",
    )
    SelectedImagesRow(
        visible = inputBarAttachmentContentArgs.selectedImageUris.isNotEmpty() && inputBarAttachmentContentArgs.isSpeechIdle,
        selectedImageUris = inputBarAttachmentContentArgs.selectedImageUris,
        onClearImage = inputBarAttachmentContentArgs.onClearImage,
    )
    SelectedFileChip(
        visible = inputBarAttachmentContentArgs.selectedFileName != null && inputBarAttachmentContentArgs.isSpeechIdle,
        fileName = inputBarAttachmentContentArgs.selectedFileName,
        onClearFile = inputBarAttachmentContentArgs.onClearFile,
    )
}

@Composable
private fun DictationNoticeChip(
    visible: Boolean,
    text: String,
    testTag: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    AnimatedVisibility(visible = visible) {
        Row(
            modifier =
                Modifier
                    .padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
                    .then(if (actionLabel == null) Modifier.testTag(testTag) else Modifier)
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceSunken,
                        borderColor = enclaveBorderColor(),
                        withShadow = false,
                        shape = EnclaveThemeAccessor.shapes.panel,
                    ).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = EnclaveThemeAccessor.spec.typography.labelMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = actionLabel,
                    style = EnclaveThemeAccessor.spec.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                    modifier =
                        Modifier
                            .testTag(testTag)
                            .clickable { onAction() },
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun PreviewCloudFallbackChipVisible() {
    DictationNoticeChip(visible = true, text = "Cloud unavailable. Transcribed on device.", testTag = "cloud_fallback_notice")
}

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun PreviewCloudFallbackChipHidden() {
    DictationNoticeChip(visible = false, text = "Cloud unavailable. Transcribed on device.", testTag = "cloud_fallback_notice")
}

@Composable
internal fun SelectedImagesRow(
    visible: Boolean,
    selectedImageUris: List<String>,
    onClearImage: (String) -> Unit,
) {
    AnimatedVisibility(visible = visible) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            selectedImageUris.forEach { uri ->
                UniversalImageAttachment(
                    uri = uri,
                    onClear = { onClearImage(uri) },
                )
            }
        }
    }
}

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
