package com.browntowndev.enclave.feature.chat.components

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.InsertPhoto
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.browntowndev.enclave.core.ui.component.UniversalImageAttachment
import com.browntowndev.enclave.core.ui.component.UniversalInputBar
import com.browntowndev.enclave.core.ui.component.UniversalPromptTextField
import com.browntowndev.enclave.core.ui.component.UniversalVoiceTrailingAction
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveActionRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDisabledActionTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.rememberEnclaveDisabledClick
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatSpeechStateUi
import com.browntowndev.enclave.feature.chat.isActiveVoiceInput
import com.browntowndev.enclave.feature.chat.toSpeechState

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun InputBar(
    inputText: String,
    speechState: ChatSpeechStateUi,
    showUndoDictationCleanup: Boolean = false,
    onUndoDictationCleanup: () -> Unit = {},
    selectedImageUris: List<String>,
    selectedFileName: String?,
    isPhotoAttachmentEnabled: Boolean,
    photoAttachmentMaxItems: Int,
    photoAttachmentDisabledReason: String?,
    selectedMode: ChatModeUi = ChatModeUi.FAST,
    isGenerating: Boolean,
    canStop: Boolean,
    isGlobalInferenceBlocked: Boolean = false,
    isLiveVoiceEnabled: Boolean = false,
    onInputChange: (String) -> Unit,
    onModeChange: (ChatModeUi) -> Unit = {},
    onSend: (String) -> Unit,
    onStopGenerating: () -> Unit,
    onImageAttach: () -> Unit,
    onFileAttach: () -> Unit,
    onClearImage: (String) -> Unit,
    onClearFile: () -> Unit,
    onMicClick: () -> Unit,
    onLiveVoiceClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var isExpanded by remember { mutableStateOf(false) }
    var showAttachmentSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState()
    val focusRequester = remember { FocusRequester() }

    val micPermissionActions =
        rememberMicPermissionActions(
            onMicClick = onMicClick,
            onLiveVoiceClick = onLiveVoiceClick,
        )

    val isSpeechIdle = speechState == ChatSpeechStateUi.Idle
    val canAttachPhoto =
        isPhotoAttachmentEnabled && selectedImageUris.size < photoAttachmentMaxItems

    val attachmentAction =
        InputBarSheetHost(
            showAttachmentSheet = showAttachmentSheet,
            sheetState = sheetState,
            canAttachPhoto = canAttachPhoto,
            photoAttachmentDisabledReason = photoAttachmentDisabledReason,
            onShowAttachmentSheetChange = { showAttachmentSheet = it },
            onImageAttach = onImageAttach,
            onFileAttach = onFileAttach,
            isActiveVoiceInput = speechState.isActiveVoiceInput,
        )

    InputBarUniversal(
        modifier = modifier,
        fieldState =
            InputBarFieldState(
                inputText = inputText, speechState = speechState,
                selectedImageUris = selectedImageUris, selectedFileName = selectedFileName,
                showUndoDictationCleanup = showUndoDictationCleanup, isSpeechIdle = isSpeechIdle,
            ),
        controlState =
            InputBarControlState(
                isExpanded = isExpanded, isGenerating = isGenerating,
                canStop = canStop, isGlobalInferenceBlocked = isGlobalInferenceBlocked,
                isLiveVoiceEnabled = isLiveVoiceEnabled,
            ),
        callbacks =
            InputBarCallbacks(
                onInputChange = onInputChange, onSend = onSend,
                onStop = onStopGenerating, onClearImage = onClearImage,
                onClearFile = onClearFile, onUndoDictationCleanup = onUndoDictationCleanup,
                onCollapse = { isExpanded = false }, onExpandToggle = { isExpanded = !isExpanded },
            ),
        micActions = micPermissionActions,
        focusRequester = focusRequester,
        attachmentAction = attachmentAction,
    )
}

private data class InputBarFieldState(
    val inputText: String,
    val speechState: ChatSpeechStateUi,
    val selectedImageUris: List<String>,
    val selectedFileName: String?,
    val showUndoDictationCleanup: Boolean,
    val isSpeechIdle: Boolean,
)

private data class InputBarControlState(
    val isExpanded: Boolean,
    val isGenerating: Boolean,
    val canStop: Boolean,
    val isGlobalInferenceBlocked: Boolean,
    val isLiveVoiceEnabled: Boolean,
)

private class InputBarCallbacks(
    val onInputChange: (String) -> Unit,
    val onSend: (String) -> Unit,
    val onStop: () -> Unit,
    val onClearImage: (String) -> Unit,
    val onClearFile: () -> Unit,
    val onUndoDictationCleanup: () -> Unit,
    val onCollapse: () -> Unit,
    val onExpandToggle: () -> Unit,
)

@Composable
private fun InputBarUniversal(
    modifier: Modifier,
    fieldState: InputBarFieldState,
    controlState: InputBarControlState,
    callbacks: InputBarCallbacks,
    micActions: MicPermissionActions,
    focusRequester: FocusRequester,
    attachmentAction: (@Composable RowScope.() -> Unit)?,
) {
    UniversalInputBar(
        isExpanded = controlState.isExpanded,
        shape = EnclaveThemeAccessor.shapes.inputBarShape,
        modifier =
            inputBarModifier(
                base = modifier,
                isExpanded = controlState.isExpanded,
                isVoiceActive = fieldState.speechState.isActiveVoiceInput,
                onClick = { focusRequester.requestFocus() },
            ),
        attachmentContent = {
            InputBarAttachmentContent(
                isSpeechIdle = fieldState.isSpeechIdle,
                showUndoDictationCleanup = fieldState.showUndoDictationCleanup,
                selectedImageUris = fieldState.selectedImageUris,
                selectedFileName = fieldState.selectedFileName,
                onUndoDictationCleanup = callbacks.onUndoDictationCleanup,
                onClearImage = callbacks.onClearImage,
                onClearFile = callbacks.onClearFile,
            )
        },
        inputContent = {
            UniversalPromptTextField(
                value = fieldState.inputText,
                onValueChange = callbacks.onInputChange,
                speechState = fieldState.speechState.toSpeechState(),
                idlePlaceholder = "Enter the Enclave",
                isExpanded = controlState.isExpanded,
                focusRequester = focusRequester,
            )
        },
        actionContent = attachmentAction,
        trailingAction = {
            UniversalVoiceTrailingAction(
                inputText = fieldState.inputText,
                speechState = fieldState.speechState.toSpeechState(),
                isGenerating = controlState.isGenerating,
                canStop = controlState.canStop,
                onSend = callbacks.onSend,
                onStop = callbacks.onStop,
                onMicClick = micActions.onMicClickWithPermission,
                isGlobalInferenceBlocked = controlState.isGlobalInferenceBlocked,
                onCollapse = callbacks.onCollapse,
                onLiveVoiceClick = micActions.onLiveVoiceClickWithPermission,
                isLiveVoiceEnabled = controlState.isLiveVoiceEnabled,
                isExpanded = controlState.isExpanded,
                onExpandToggle = callbacks.onExpandToggle,
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputBarSheetHost(
    showAttachmentSheet: Boolean,
    sheetState: androidx.compose.material3.SheetState,
    canAttachPhoto: Boolean,
    photoAttachmentDisabledReason: String?,
    onShowAttachmentSheetChange: (Boolean) -> Unit,
    onImageAttach: () -> Unit,
    onFileAttach: () -> Unit,
    isActiveVoiceInput: Boolean,
): (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? {
    InputBarAttachmentSheetHost(
        showAttachmentSheet = showAttachmentSheet,
        sheetState = sheetState,
        canAttachPhoto = canAttachPhoto,
        photoAttachmentDisabledReason = photoAttachmentDisabledReason,
        onShowAttachmentSheetChange = onShowAttachmentSheetChange,
        onImageAttach = onImageAttach,
        onFileAttach = onFileAttach,
    )
    return inputBarAttachmentAction(
        isActiveVoiceInput = isActiveVoiceInput,
        onShowAttachmentSheet = { onShowAttachmentSheetChange(true) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputBarAttachmentSheetHost(
    showAttachmentSheet: Boolean,
    sheetState: androidx.compose.material3.SheetState,
    canAttachPhoto: Boolean,
    photoAttachmentDisabledReason: String?,
    onShowAttachmentSheetChange: (Boolean) -> Unit,
    onImageAttach: () -> Unit,
    onFileAttach: () -> Unit,
) {
    AttachmentSheetContent(
        visible = showAttachmentSheet,
        sheetState = sheetState,
        canAttachPhoto = canAttachPhoto,
        photoAttachmentDisabledReason = photoAttachmentDisabledReason,
        onDismiss = { onShowAttachmentSheetChange(false) },
        onImageAttachClick = {
            onShowAttachmentSheetChange(false)
            onImageAttach()
        },
        onFileAttachClick = {
            onShowAttachmentSheetChange(false)
            onFileAttach()
        },
    )
}

private fun inputBarAttachmentAction(
    isActiveVoiceInput: Boolean,
    onShowAttachmentSheet: () -> Unit,
): (@Composable RowScope.() -> Unit)? =
    if (isActiveVoiceInput) {
        null
    } else {
        {
            EnclaveIconButton(
                onClick = onShowAttachmentSheet,
                icon = Icons.Default.Add,
                contentDescription = "Show attachment options",
            )
        }
    }

private class MicPermissionActions(
    val onMicClickWithPermission: () -> Unit,
    val onLiveVoiceClickWithPermission: () -> Unit,
)

@Composable
private fun rememberMicPermissionActions(
    onMicClick: () -> Unit,
    onLiveVoiceClick: () -> Unit,
): MicPermissionActions {
    val context = LocalContext.current

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            if (isGranted) {
                onMicClick()
            } else {
                Toast.makeText(context, "Microphone permission is required for speech-to-text", Toast.LENGTH_SHORT).show()
            }
        }

    val liveVoicePermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            if (isGranted) {
                onLiveVoiceClick()
            } else {
                Toast.makeText(context, "Microphone permission is required for Live Voice", Toast.LENGTH_SHORT).show()
            }
        }

    return MicPermissionActions(
        onMicClickWithPermission = {
            if (hasMicPermission(context)) {
                onMicClick()
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onLiveVoiceClickWithPermission = {
            if (hasMicPermission(context)) {
                onLiveVoiceClick()
            } else {
                liveVoicePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
    )
}

private fun inputBarModifier(
    base: Modifier,
    isExpanded: Boolean,
    isVoiceActive: Boolean,
    onClick: () -> Unit,
): Modifier =
    base.then(
        if (!isExpanded && !isVoiceActive) {
            Modifier.clickable { onClick() }
        } else {
            Modifier
        },
    )

private fun hasMicPermission(context: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachmentSheetContent(
    visible: Boolean,
    sheetState: androidx.compose.material3.SheetState,
    canAttachPhoto: Boolean,
    photoAttachmentDisabledReason: String?,
    onDismiss: () -> Unit,
    onImageAttachClick: () -> Unit,
    onFileAttachClick: () -> Unit,
) {
    if (!visible) return
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
            enabled = canAttachPhoto,
            disabledReason = photoAttachmentDisabledReason,
        )
        Spacer(modifier = Modifier.height(8.dp))
        AttachmentMenuItem(
            icon = Icons.Default.AttachFile,
            label = "Attach File",
            onClick = onFileAttachClick,
        )
    }
}

@Composable
private fun InputBarAttachmentContent(
    isSpeechIdle: Boolean,
    showUndoDictationCleanup: Boolean,
    selectedImageUris: List<String>,
    selectedFileName: String?,
    onUndoDictationCleanup: () -> Unit,
    onClearImage: (String) -> Unit,
    onClearFile: () -> Unit,
) {
    UndoDictationChip(
        visible = showUndoDictationCleanup && isSpeechIdle,
        onUndoDictationCleanup = onUndoDictationCleanup,
    )
    SelectedImagesRow(
        visible = selectedImageUris.isNotEmpty() && isSpeechIdle,
        selectedImageUris = selectedImageUris,
        onClearImage = onClearImage,
    )
    SelectedFileChip(
        visible = selectedFileName != null && isSpeechIdle,
        fileName = selectedFileName,
        onClearFile = onClearFile,
    )
}

@Composable
private fun UndoDictationChip(
    visible: Boolean,
    onUndoDictationCleanup: () -> Unit,
) {
    // ENC-1157: one-tap undo back to the raw transcript after a
    // dictation cleanup changed the inserted text.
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
            Text(
                text = "Dictation cleaned up",
                style = EnclaveThemeAccessor.spec.typography.labelMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Undo",
                style = EnclaveThemeAccessor.spec.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
                modifier =
                    Modifier
                        .testTag("undo_dictation_cleanup")
                        .clickable { onUndoDictationCleanup() },
            )
        }
    }
}

@Composable
private fun SelectedImagesRow(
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
private fun SelectedFileChip(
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
private fun AttachmentMenuItem(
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
