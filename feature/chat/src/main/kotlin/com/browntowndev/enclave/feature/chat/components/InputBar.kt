package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.browntowndev.enclave.core.ui.component.UniversalInputBar
import com.browntowndev.enclave.core.ui.component.UniversalPromptTextField
import com.browntowndev.enclave.core.ui.component.UniversalVoiceTrailingAction
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.delegates.SpeechNoticeState
import com.browntowndev.enclave.feature.chat.ChatSpeechStateUi
import com.browntowndev.enclave.feature.chat.isActiveVoiceInput
import com.browntowndev.enclave.feature.chat.toSpeechState

@OptIn(ExperimentalMaterial3Api::class)
// ENC-943 (LongParameterList, 26 params): Compose hoisting: parameters are this composable's state/callback surface; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-943 (UnusedParameter): selectedMode/onModeChange are accepted for call-site compatibility and ignored by this composable variant; grouping rejected: extraction would scatter this cohesive declaration.
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun InputBar(
    inputText: String,
    speechState: ChatSpeechStateUi,
    dictationNotices: SpeechNoticeState = SpeechNoticeState(),
    onUndoDictationCleanup: () -> Unit = {},
    selectedImageUris: List<String>,
    selectedFileName: String?,
    isPhotoAttachmentEnabled: Boolean,
    photoAttachmentMaxItems: Int,
    photoAttachmentDisabledReason: String?,
    selectedMode: ChatModeUi = ChatModeUi.DEFAULT,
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
    pendingSteer: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var isExpanded by remember { mutableStateOf(false) }
    var showAttachmentSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
                dictationNotices = dictationNotices, isSpeechIdle = isSpeechIdle,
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
            pendingSteer = pendingSteer,
        ),
        modifier = modifier,
    )
}

private data class InputBarFieldState(
    val inputText: String,
    val speechState: ChatSpeechStateUi,
    val selectedImageUris: List<String>,
    val selectedFileName: String?,
    val dictationNotices: SpeechNoticeState,
    val isSpeechIdle: Boolean,
)

private data class InputBarControlState(
    val isExpanded: Boolean,
    val isGenerating: Boolean,
    val canStop: Boolean,
    val isGlobalInferenceBlocked: Boolean,
    val isLiveVoiceEnabled: Boolean,
)

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
    val pendingSteer: (@Composable () -> Unit)? = null,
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
            inputBarUniversalArgs.pendingSteer?.invoke()
            InputBarAttachmentContent(
                inputBarAttachmentContentArgs = InputBarAttachmentContentArgs(
                    isSpeechIdle = inputBarUniversalArgs.fieldState.isSpeechIdle,
                    dictationNotices = inputBarUniversalArgs.fieldState.dictationNotices,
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
internal data class InputBarSheetHostArgs(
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
        inputBarSheetHostArgs = inputBarSheetHostArgs,
    )
    return inputBarAttachmentAction(
        isActiveVoiceInput = inputBarSheetHostArgs.isActiveVoiceInput,
        onShowAttachmentSheet = { inputBarSheetHostArgs.onShowAttachmentSheetChange(true) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputBarAttachmentSheetHost(
    inputBarSheetHostArgs: InputBarSheetHostArgs,
) {
    AttachmentSheetContent(
        inputBarSheetHostArgs = inputBarSheetHostArgs,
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

internal class MicPermissionActions(
    val onMicClickWithPermission: () -> Unit,
    val onLiveVoiceClickWithPermission: () -> Unit,
)
