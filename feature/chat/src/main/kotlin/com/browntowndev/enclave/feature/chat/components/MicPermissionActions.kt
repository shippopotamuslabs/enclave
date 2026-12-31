package com.browntowndev.enclave.feature.chat.components

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

internal class MicPermissionActions(
    val onMicClickWithPermission: () -> Unit,
    val onLiveVoiceClickWithPermission: () -> Unit,
)

@Composable
internal fun rememberMicPermissionActions(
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

internal fun hasMicPermission(context: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED
