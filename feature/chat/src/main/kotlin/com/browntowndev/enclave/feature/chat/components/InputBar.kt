package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.UniversalInputBar
import com.browntowndev.enclave.core.ui.component.UniversalPromptTextField
import com.browntowndev.enclave.core.ui.component.UniversalVoiceTrailingAction
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.SteerEditUi
import com.browntowndev.enclave.feature.chat.delegates.SpeechNoticeState
import com.browntowndev.enclave.feature.chat.ChatSpeechStateUi
import com.browntowndev.enclave.feature.chat.isActiveVoiceInput
import com.browntowndev.enclave.feature.chat.toSpeechState

@OptIn(ExperimentalMaterial3Api::class)
// ENC-943 (UnusedParameter): selectedMode/onModeChange are accepted for call-site compatibility and ignored by this composable variant; grouping rejected: extraction would scatter this cohesive declaration.
// ENC-1437 (LongParameterList, kept): InputBar hoisted input/attachment/mode surface used by ChatScreen and previews; sub-holders already group its internals, the top-level contract stays explicit.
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
    steerEdit: SteerEditUi? = null,
    steerEditPosition: Int = 0,
    steerEditTotal: Int = 0,
    onSteerEditTextChange: (String) -> Unit = {},
    onSaveSteerEdit: () -> Unit = {},
    onCancelSteerEdit: () -> Unit = {},
    onRemoveSteerFromQueue: () -> Unit = {},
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
            steerEditState =
                steerEdit?.let { edit ->
                    SteerEditBarState(
                        edit = edit, position = steerEditPosition, total = steerEditTotal,
                        onTextChange = onSteerEditTextChange, onSave = onSaveSteerEdit,
                        onCancel = onCancelSteerEdit, onRemove = onRemoveSteerFromQueue,
                    )
                },
        ),
        modifier = modifier,
    )
}

internal fun inputBarModifier(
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

// ENC-1437 (LongParameterList, kept): already-grouped InputBar callback holder; splitting its 8 lambdas into sub-bundles would scatter the single InputBar construction site.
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
    val steerEditState: SteerEditBarState? = null,
)

@Composable
private fun InputBarUniversal(
    inputBarUniversalArgs: InputBarUniversalArgs,
    modifier: Modifier,
) {
    // ENC-1355 edit mode: the same bar transforms in place. The banner
    // takes the attachment slot, the existing prompt field renders the edit
    // draft with normal styling, and the action row carries Remove / Cancel
    // / Save. Attach, chips, and every trailing action step aside.
    val steerEditState = inputBarUniversalArgs.steerEditState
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
            InputBarAttachmentSlot(
                inputBarUniversalArgs = inputBarUniversalArgs,
                steerEditState = steerEditState,
            )
        },
        inputContent = {
            InputBarPromptField(
                inputBarUniversalArgs = inputBarUniversalArgs,
                steerEditState = steerEditState,
            )
        },
        actionContent =
            if (steerEditState != null) {
                { SteerEditActionRow(steerEditBarState = steerEditState) }
            } else {
                inputBarUniversalArgs.attachmentAction
            },
        trailingAction =
            if (steerEditState != null) {
                null
            } else {
                { InputBarTrailingAction(inputBarUniversalArgs = inputBarUniversalArgs) }
            },
    )
}

@Composable
private fun InputBarAttachmentSlot(
    inputBarUniversalArgs: InputBarUniversalArgs,
    steerEditState: SteerEditBarState?,
) {
    if (steerEditState != null) {
        SteerEditBanner(position = steerEditState.position, total = steerEditState.total)
    } else {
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
    }
}

@Composable
private fun InputBarPromptField(
    inputBarUniversalArgs: InputBarUniversalArgs,
    steerEditState: SteerEditBarState?,
) {
    UniversalPromptTextField(
        value = steerEditState?.edit?.draft ?: inputBarUniversalArgs.fieldState.inputText,
        onValueChange = steerEditState?.onTextChange ?: inputBarUniversalArgs.callbacks.onInputChange,
        speechState = inputBarUniversalArgs.fieldState.speechState.toSpeechState(),
        idlePlaceholder = "Enter the Enclave",
        isExpanded = inputBarUniversalArgs.controlState.isExpanded,
        focusRequester = inputBarUniversalArgs.focusRequester,
    )
}

@Composable
private fun InputBarTrailingAction(inputBarUniversalArgs: InputBarUniversalArgs) {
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
}

/** Edit-mode bundle (ENC-1355): the held steer, its live position, and the edit callbacks. */
internal data class SteerEditBarState(
    val edit: SteerEditUi,
    val position: Int,
    val total: Int,
    val onTextChange: (String) -> Unit,
    val onSave: () -> Unit,
    val onCancel: () -> Unit,
    val onRemove: () -> Unit,
)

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
    AttachmentSheetContent(
        inputBarSheetHostArgs = inputBarSheetHostArgs,
    )
    return inputBarAttachmentAction(
        isActiveVoiceInput = inputBarSheetHostArgs.isActiveVoiceInput,
        onShowAttachmentSheet = { inputBarSheetHostArgs.onShowAttachmentSheetChange(true) },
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
