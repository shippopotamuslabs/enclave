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
            inputBarSheetHostArgs = InputBarSheetHostArgs(
                showAttachmentSheet = showAttachmentSheet,
                sheetState = sheetState,
                canAttachPhoto = canAttachPhoto,
                photoAttachmentDisabledReason = photoAttachmentDisabledReason,
                onShowAttachmentSheetChange = { showAttachmentSheet = it },
                onImageAttach = onImageAttach,
                onFileAttach = onFileAttach,
                isActiveVoiceInput = speechState.isActiveVoiceInput,
            ),
        )

    InputBarUniversal(
        inputBarUniversalArgs = InputBarUniversalArgs(
            fieldState = InputBarFieldState(
                inputText = inputText, speechState = speechState,
                selectedImageUris = selectedImageUris, selectedFileName = selectedFileName,
                showUndoDictationCleanup = showUndoDictationCleanup, isSpeechIdle = isSpeechIdle,
            ),
            controlState = InputBarControlState(
                isExpanded = isExpanded, isGenerating = isGenerating,
                canStop = canStop, isGlobalInferenceBlocked = isGlobalInferenceBlocked,
                isLiveVoiceEnabled = isLiveVoiceEnabled,
            ),
            callbacks = InputBarCallbacks(
                onInputChange = onInputChange, onSend = onSend,
                onStop = onStopGenerating, onClearImage = onClearImage,
                onClearFile = onClearFile, onUndoDictationCleanup = onUndoDictationCleanup,
                onCollapse = { isExpanded = false }, onExpandToggle = { isExpanded = !isExpanded },
            ),
            micActions = micPermissionActions,
            focusRequester = focusRequester,
            attachmentAction = attachmentAction,
        ),
        modifier = modifier,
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

private data class InputBarUniversalArgs(
    val fieldState: InputBarFieldState,
    val controlState: InputBarControlState,
    val callbacks: InputBarCallbacks,
    val micActions: MicPermissionActions,
    val focusRequester: FocusRequester,
    val attachmentAction: (@Composable RowScope.() -> Unit)?,
)

@Composable
private fun InputBarUniversal(
    inputBarUniversalArgs: InputBarUniversalArgs,
    modifier: Modifier,
) {
    UniversalInputBar(
        isExpanded = inputBarUniversalArgs.controlState.isExpanded,
        shape = EnclaveThemeAccessor.shapes.inputBarShape,
        modifier =
            inputBarModifier(
                base = modifier,
                isExpanded = inputBarUniversalArgs.controlState.isExpanded,
                isVoiceActive = inputBarUniversalArgs.fieldState.speechState.isActiveVoiceInput,
                onClick = { inputBarUniversalArgs.focusRequester.requestFocus() },
            ),
        attachmentContent = {
            InputBarAttachmentContent(
                inputBarAttachmentContentArgs = InputBarAttachmentContentArgs(
                    isSpeechIdle = inputBarUniversalArgs.fieldState.isSpeechIdle,
                    showUndoDictationCleanup = inputBarUniversalArgs.fieldState.showUndoDictationCleanup,
                    selectedImageUris = inputBarUniversalArgs.fieldState.selectedImageUris,
                    selectedFileName = inputBarUniversalArgs.fieldState.selectedFileName,
                    onUndoDictationCleanup = inputBarUniversalArgs.callbacks.onUndoDictationCleanup,
                    onClearImage = inputBarUniversalArgs.callbacks.onClearImage,
                    onClearFile = inputBarUniversalArgs.callbacks.onClearFile,
                ),
            )
        },
        inputContent = {
            UniversalPromptTextField(
                value = inputBarUniversalArgs.fieldState.inputText,
                onValueChange = inputBarUniversalArgs.callbacks.onInputChange,
                speechState = inputBarUniversalArgs.fieldState.speechState.toSpeechState(),
                idlePlaceholder = "Enter the Enclave",
                isExpanded = inputBarUniversalArgs.controlState.isExpanded,
                focusRequester = inputBarUniversalArgs.focusRequester,
            )
        },
        actionContent = inputBarUniversalArgs.attachmentAction,
        trailingAction = {
            UniversalVoiceTrailingAction(
                inputText = inputBarUniversalArgs.fieldState.inputText,
                speechState = inputBarUniversalArgs.fieldState.speechState.toSpeechState(),
                isGenerating = inputBarUniversalArgs.controlState.isGenerating,
                canStop = inputBarUniversalArgs.controlState.canStop,
                onSend = inputBarUniversalArgs.callbacks.onSend,
                onStop = inputBarUniversalArgs.callbacks.onStop,
                onMicClick = inputBarUniversalArgs.micActions.onMicClickWithPermission,
                isGlobalInferenceBlocked = inputBarUniversalArgs.controlState.isGlobalInferenceBlocked,
                onCollapse = inputBarUniversalArgs.callbacks.onCollapse,
                onLiveVoiceClick = inputBarUniversalArgs.micActions.onLiveVoiceClickWithPermission,
                isLiveVoiceEnabled = inputBarUniversalArgs.controlState.isLiveVoiceEnabled,
                isExpanded = inputBarUniversalArgs.controlState.isExpanded,
                onExpandToggle = inputBarUniversalArgs.callbacks.onExpandToggle,
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
private data class InputBarSheetHostArgs(
    val showAttachmentSheet: Boolean,
    val sheetState: androidx.compose.material3.SheetState,
    val canAttachPhoto: Boolean,
    val photoAttachmentDisabledReason: String?,
    val onShowAttachmentSheetChange: (Boolean) -> Unit,
    val onImageAttach: () -> Unit,
    val onFileAttach: () -> Unit,
    val isActiveVoiceInput: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputBarSheetHost(
    inputBarSheetHostArgs: InputBarSheetHostArgs,
): (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? {
    InputBarAttachmentSheetHost(
        inputBarAttachmentSheetHostArgs = InputBarAttachmentSheetHostArgs(
            showAttachmentSheet = inputBarSheetHostArgs.showAttachmentSheet,
            sheetState = inputBarSheetHostArgs.sheetState,
            canAttachPhoto = inputBarSheetHostArgs.canAttachPhoto,
            photoAttachmentDisabledReason = inputBarSheetHostArgs.photoAttachmentDisabledReason,
            onShowAttachmentSheetChange = inputBarSheetHostArgs.onShowAttachmentSheetChange,
            onImageAttach = inputBarSheetHostArgs.onImageAttach,
            onFileAttach = inputBarSheetHostArgs.onFileAttach,
        ),
    )
    return inputBarAttachmentAction(
        isActiveVoiceInput = inputBarSheetHostArgs.isActiveVoiceInput,
        onShowAttachmentSheet = { inputBarSheetHostArgs.onShowAttachmentSheetChange(true) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
private data class InputBarAttachmentSheetHostArgs(
    val showAttachmentSheet: Boolean,
    val sheetState: androidx.compose.material3.SheetState,
    val canAttachPhoto: Boolean,
    val photoAttachmentDisabledReason: String?,
    val onShowAttachmentSheetChange: (Boolean) -> Unit,
    val onImageAttach: () -> Unit,
    val onFileAttach: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputBarAttachmentSheetHost(
    inputBarAttachmentSheetHostArgs: InputBarAttachmentSheetHostArgs,
) {
    AttachmentSheetContent(
        attachmentSheetContentArgs = AttachmentSheetContentArgs(
            visible = inputBarAttachmentSheetHostArgs.showAttachmentSheet,
            sheetState = inputBarAttachmentSheetHostArgs.sheetState,
            canAttachPhoto = inputBarAttachmentSheetHostArgs.canAttachPhoto,
            photoAttachmentDisabledReason = inputBarAttachmentSheetHostArgs.photoAttachmentDisabledReason,
            onDismiss = { inputBarAttachmentSheetHostArgs.onShowAttachmentSheetChange(false) },
            onImageAttachClick = {
            inputBarAttachmentSheetHostArgs.onShowAttachmentSheetChange(false)
            inputBarAttachmentSheetHostArgs.onImageAttach()
        },
            onFileAttachClick = {
            inputBarAttachmentSheetHostArgs.onShowAttachmentSheetChange(false)
            inputBarAttachmentSheetHostArgs.onFileAttach()
        },
        ),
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
private data class AttachmentSheetContentArgs(
    val visible: Boolean,
    val sheetState: androidx.compose.material3.SheetState,
    val canAttachPhoto: Boolean,
    val photoAttachmentDisabledReason: String?,
    val onDismiss: () -> Unit,
    val onImageAttachClick: () -> Unit,
    val onFileAttachClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachmentSheetContent(
    attachmentSheetContentArgs: AttachmentSheetContentArgs,
) {
    if (!attachmentSheetContentArgs.visible) return
    EnclaveModalBottomSheet(
        onDismissRequest = attachmentSheetContentArgs.onDismiss,
        sheetState = attachmentSheetContentArgs.sheetState,
    ) {
        EnclaveSheetHeader(
            title = "Attach",
            onDismiss = attachmentSheetContentArgs.onDismiss,
        )
        Spacer(modifier = Modifier.height(8.dp))
        AttachmentMenuItem(
            icon = Icons.Default.InsertPhoto,
            label = "Attach Photo",
            onClick = attachmentSheetContentArgs.onImageAttachClick,
            enabled = attachmentSheetContentArgs.canAttachPhoto,
            disabledReason = attachmentSheetContentArgs.photoAttachmentDisabledReason,
        )
        Spacer(modifier = Modifier.height(8.dp))
        AttachmentMenuItem(
            icon = Icons.Default.AttachFile,
            label = "Attach File",
            onClick = attachmentSheetContentArgs.onFileAttachClick,
        )
    }
}

private data class InputBarAttachmentContentArgs(
    val isSpeechIdle: Boolean,
    val showUndoDictationCleanup: Boolean,
    val selectedImageUris: List<String>,
    val selectedFileName: String?,
    val onUndoDictationCleanup: () -> Unit,
    val onClearImage: (String) -> Unit,
    val onClearFile: () -> Unit,
)

@Composable
private fun InputBarAttachmentContent(
    inputBarAttachmentContentArgs: InputBarAttachmentContentArgs,
) {
    UndoDictationChip(
        visible = inputBarAttachmentContentArgs.showUndoDictationCleanup && inputBarAttachmentContentArgs.isSpeechIdle,
        onUndoDictationCleanup = inputBarAttachmentContentArgs.onUndoDictationCleanup,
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
