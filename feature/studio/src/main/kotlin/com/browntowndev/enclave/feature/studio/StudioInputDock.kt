package com.browntowndev.enclave.feature.studio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.UniversalImageAttachment
import com.browntowndev.enclave.core.ui.component.UniversalInputBar
import com.browntowndev.enclave.core.ui.component.UniversalPromptTextField
import com.browntowndev.enclave.core.ui.component.UniversalVoiceTrailingAction
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
private class StudioDockState(
    val prompt: String,
    val speechState: StudioSpeechStateUi,
    val mediaType: StudioMediaTypeUi,
    val referenceImageUri: String?,
    val referenceMediaType: StudioMediaTypeUi?,
    val isGenerating: Boolean,
    val isContinualGenerationActive: Boolean,
    val hasImageEditModel: Boolean,
    val hasImageToVideoModel: Boolean,
    val isImageGenerationConfigured: Boolean,
)

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
private class StudioDockCallbacks(
    val onPromptChange: (String) -> Unit,
    val onReferenceImageClick: () -> Unit,
    val onClearReferenceImage: () -> Unit,
    val onMicClick: () -> Unit,
    val onGenerateClick: () -> Unit,
    val onNavigateToSettings: () -> Unit,
    val onCollapse: () -> Unit,
    val onExpandToggle: () -> Unit,
)

@Composable
@Suppress("LongParameterList")
internal fun StudioInputDock(
    prompt: String,
    speechState: StudioSpeechStateUi,
    mediaType: StudioMediaTypeUi,
    referenceImageUri: String?,
    referenceMediaType: StudioMediaTypeUi?,
    isGenerating: Boolean,
    isContinualGenerationActive: Boolean,
    hasImageEditModel: Boolean,
    hasImageToVideoModel: Boolean,
    isImageGenerationConfigured: Boolean,
    onPromptChange: (String) -> Unit,
    onReferenceImageClick: () -> Unit,
    onClearReferenceImage: () -> Unit,
    onMicClick: () -> Unit,
    onGenerateClick: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = isExpanded) {
        isExpanded = false
    }

    val dockState =
        StudioDockState(
            prompt = prompt,
            speechState = speechState,
            mediaType = mediaType,
            referenceImageUri = referenceImageUri,
            referenceMediaType = referenceMediaType,
            isGenerating = isGenerating,
            isContinualGenerationActive = isContinualGenerationActive,
            hasImageEditModel = hasImageEditModel,
            hasImageToVideoModel = hasImageToVideoModel,
            isImageGenerationConfigured = isImageGenerationConfigured,
        )
    val dockCallbacks =
        StudioDockCallbacks(
            onPromptChange = onPromptChange,
            onReferenceImageClick = onReferenceImageClick,
            onClearReferenceImage = onClearReferenceImage,
            onMicClick = onMicClick,
            onGenerateClick = onGenerateClick,
            onNavigateToSettings = onNavigateToSettings,
            onCollapse = { isExpanded = false },
            onExpandToggle = { isExpanded = !isExpanded },
        )
    StudioDockBar(modifier = modifier, isExpanded = isExpanded, state = dockState, callbacks = dockCallbacks)
}

@Composable
private fun StudioDockBar(
    modifier: Modifier,
    isExpanded: Boolean,
    state: StudioDockState,
    callbacks: StudioDockCallbacks,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth(),
    ) {
        UniversalInputBar(
            isExpanded = isExpanded,
            attachmentContent = studioDockAttachmentContent(state, callbacks),
            inputContent = studioDockInputContent(state, isExpanded, callbacks),
            actionContent = studioDockActionContent(state, callbacks),
            trailingAction = { StudioDockTrailingAction(state = state, callbacks = callbacks, isExpanded = isExpanded) },
        )
    }
}

private fun studioDockAttachmentContent(
    state: StudioDockState,
    callbacks: StudioDockCallbacks,
): (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? =
    state.referenceImageUri?.let { uri ->
        {
            UniversalImageAttachment(
                uri = uri,
                isVideo = state.referenceMediaType == StudioMediaTypeUi.VIDEO,
                onClear = callbacks.onClearReferenceImage,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
            )
        }
    }

private fun studioDockInputContent(
    state: StudioDockState,
    isExpanded: Boolean,
    callbacks: StudioDockCallbacks,
): @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
    if (state.isImageGenerationConfigured) {
        StudioPromptField(
            prompt = state.prompt,
            speechState = state.speechState,
            isExpanded = isExpanded,
            onPromptChange = { callbacks.onPromptChange(it) },
        )
    } else {
        Text(
            text = STUDIO_IMAGE_UNCONFIGURED_DOCK_HINT,
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

private fun studioDockActionContent(
    state: StudioDockState,
    callbacks: StudioDockCallbacks,
): (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? =
    when {
        !state.isImageGenerationConfigured -> {
            {
                EnclaveIconButton(
                    onClick = callbacks.onNavigateToSettings,
                    icon = Icons.Default.Settings,
                    contentDescription = STUDIO_IMAGE_UNCONFIGURED_CTA,
                )
            }
        }
        state.speechState.isActiveVoiceInput -> null
        else -> {
            {
                ReferenceImageAction(
                    mediaType = state.mediaType,
                    hasReferenceImage = state.referenceImageUri != null,
                    hasImageEditModel = state.hasImageEditModel,
                    hasImageToVideoModel = state.hasImageToVideoModel,
                    onReferenceImageClick = callbacks.onReferenceImageClick,
                )
            }
        }
    }

@Composable
private fun StudioDockTrailingAction(
    state: StudioDockState,
    callbacks: StudioDockCallbacks,
    isExpanded: Boolean,
) {
    UniversalVoiceTrailingAction(
        inputText = state.prompt,
        speechState = state.speechState.toDomain(),
        isGenerating = state.isGenerating || state.isContinualGenerationActive,
        canStop = true,
        isGlobalInferenceBlocked = !state.isImageGenerationConfigured,
        hasSendableContent =
            state.prompt.isNotBlank() && !state.isGenerating && !state.isContinualGenerationActive,
        onSend = { callbacks.onGenerateClick() },
        onStop = callbacks.onGenerateClick,
        onMicClick = callbacks.onMicClick,
        onCollapse = callbacks.onCollapse,
        isExpanded = isExpanded,
        onExpandToggle = callbacks.onExpandToggle,
    )
}

@Composable
internal fun StudioPromptField(
    prompt: String,
    speechState: StudioSpeechStateUi,
    isExpanded: Boolean,
    onPromptChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    UniversalPromptTextField(
        value = prompt,
        onValueChange = onPromptChange,
        speechState = speechState.toDomain(),
        idlePlaceholder = "Describe what to create...",
        isExpanded = isExpanded,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
internal fun ReferenceImageAction(
    mediaType: StudioMediaTypeUi,
    hasReferenceImage: Boolean,
    hasImageEditModel: Boolean,
    hasImageToVideoModel: Boolean,
    onReferenceImageClick: () -> Unit,
) {
    val isEnabled =
        when (mediaType) {
            StudioMediaTypeUi.IMAGE -> hasImageEditModel
            StudioMediaTypeUi.VIDEO -> hasImageToVideoModel
            else -> false
        }
    val shouldShow = mediaType == StudioMediaTypeUi.IMAGE || mediaType == StudioMediaTypeUi.VIDEO

    if (shouldShow) {
        EnclaveIconButton(
            onClick = onReferenceImageClick,
            enabled = isEnabled,
            icon = if (hasReferenceImage) Icons.Default.Edit else Icons.Default.AddPhotoAlternate,
            contentDescription = "Reference image",
            iconTint = if (isEnabled) {
                EnclaveThemeAccessor.colors.accent
            } else {
                EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.38f)
            },
            withShadow = isEnabled,
        )
    }
}
