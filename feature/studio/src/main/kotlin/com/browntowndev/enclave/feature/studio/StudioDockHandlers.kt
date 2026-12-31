package com.browntowndev.enclave.feature.studio

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

private fun referenceImageClickEnabled(
    mediaType: StudioMediaTypeUi,
    hasImageEditModel: Boolean,
    hasImageToVideoModel: Boolean,
): Boolean =
    when (mediaType) {
        StudioMediaTypeUi.IMAGE -> hasImageEditModel
        StudioMediaTypeUi.VIDEO -> hasImageToVideoModel
        else -> false
    }

private fun referenceImageUnavailableMessage(mediaType: StudioMediaTypeUi): String =
    when (mediaType) {
        StudioMediaTypeUi.IMAGE -> STUDIO_REFERENCE_IMAGE_EDIT_UNAVAILABLE
        StudioMediaTypeUi.VIDEO -> STUDIO_REFERENCE_I2V_UNAVAILABLE
        else -> ""
    }

@Composable
private fun rememberStudioImagePickerLauncher(
    onUpdateReferenceImage: (String?) -> Unit,
): androidx.activity.compose.ManagedActivityResultLauncher<String, android.net.Uri?> =
    rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        uri?.let { onUpdateReferenceImage(it.toString()) }
    }

@Composable
private fun rememberStudioMicPermissionLauncher(
    context: android.content.Context,
    onMicClick: () -> Unit,
): androidx.activity.compose.ManagedActivityResultLauncher<String, Boolean> =
    rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        handleStudioMicPermissionResult(isGranted, context, onMicClick)
    }

private fun handleStudioMicPermissionResult(
    isGranted: Boolean,
    context: android.content.Context,
    onMicClick: () -> Unit,
) {
    if (isGranted) {
        onMicClick()
    } else {
        Toast.makeText(context, "Microphone permission is required for speech-to-text", Toast.LENGTH_SHORT).show()
    }
}

private fun handleStudioReferenceImageClick(
    mediaType: StudioMediaTypeUi,
    hasImageEditModel: Boolean,
    hasImageToVideoModel: Boolean,
    imagePickerLauncher: androidx.activity.compose.ManagedActivityResultLauncher<String, android.net.Uri?>,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
) {
    if (referenceImageClickEnabled(mediaType, hasImageEditModel, hasImageToVideoModel)) {
        imagePickerLauncher.launch("image/*")
    } else {
        val message = referenceImageUnavailableMessage(mediaType)
        if (message.isNotEmpty()) {
            onShowSnackbar(message, "DISMISS", null)
        }
    }
}

private fun handleStudioMicClick(
    context: android.content.Context,
    permissionLauncher: androidx.activity.compose.ManagedActivityResultLauncher<String, Boolean>,
    onMicClick: () -> Unit,
) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
        onMicClick()
    } else {
        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
}

private fun handleStudioGenerateClick(
    isGenerating: Boolean,
    isContinualGenerationActive: Boolean,
    onGenerationStart: () -> Unit,
    onGenerate: () -> Unit,
) {
    if (!isGenerating && !isContinualGenerationActive) {
        onGenerationStart()
    }
    onGenerate()
}

@Composable
internal fun rememberStudioDockHandlers(
    rememberStudioDockHandlersArgs: RememberStudioDockHandlersArgs,
): StudioDockHandlers {
    val context = LocalContext.current
    val imagePickerLauncher = rememberStudioImagePickerLauncher(rememberStudioDockHandlersArgs.onUpdateReferenceImage)
    val permissionLauncher = rememberStudioMicPermissionLauncher(context, rememberStudioDockHandlersArgs.onMicClick)

    return StudioDockHandlers(
        onReferenceImageClick = {
            handleStudioReferenceImageClick(
                mediaType = rememberStudioDockHandlersArgs.uiState.mediaType,
                hasImageEditModel = rememberStudioDockHandlersArgs.uiState.hasImageEditModel,
                hasImageToVideoModel = rememberStudioDockHandlersArgs.uiState.hasImageToVideoModel,
                imagePickerLauncher = imagePickerLauncher,
                onShowSnackbar = rememberStudioDockHandlersArgs.onShowSnackbar,
            )
        },
        onMicClick = {
            handleStudioMicClick(context, permissionLauncher, rememberStudioDockHandlersArgs.onMicClick)
        },
        onGenerateClick = {
            handleStudioGenerateClick(
                isGenerating = rememberStudioDockHandlersArgs.uiState.isGenerating,
                isContinualGenerationActive = rememberStudioDockHandlersArgs.uiState.isContinualGenerationActive,
                onGenerationStart = rememberStudioDockHandlersArgs.onGenerationStart,
                onGenerate = rememberStudioDockHandlersArgs.onGenerate,
            )
        },
    )
}

internal class StudioDockHandlers(
    val onReferenceImageClick: () -> Unit,
    val onMicClick: () -> Unit,
    val onGenerateClick: () -> Unit,
)

internal data class RememberStudioDockHandlersArgs(
    val uiState: StudioUiState,
    val onUpdateReferenceImage: (String?) -> Unit,
    val onMicClick: () -> Unit,
    val onGenerate: () -> Unit,
    val onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    val onGenerationStart: () -> Unit,
)
