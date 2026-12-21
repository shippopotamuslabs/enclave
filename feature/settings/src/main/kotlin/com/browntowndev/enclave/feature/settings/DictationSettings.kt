package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Dictation mode/style pickers (ENC-1157), following the Appearance
 * segmented-control pattern. Cloud transcription is offered only while
 * signed in (Provided picker precedent); signed out, the Local segment
 * is the only option and dictation stays on-device.
 */
internal fun transcriptionModeOptions(isSignedIn: Boolean): List<TranscriptionModeUi> =
    if (isSignedIn) {
        listOf(TranscriptionModeUi.LOCAL, TranscriptionModeUi.CLOUD)
    } else {
        listOf(TranscriptionModeUi.LOCAL)
    }

@Composable
internal fun DictationSettingsSection(
    transcriptionMode: TranscriptionModeUi,
    dictationStyle: DictationStyleUi,
    isSignedIn: Boolean,
    onTranscriptionModeChange: (TranscriptionModeUi) -> Unit,
    onDictationStyleChange: (DictationStyleUi) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Transcription",
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text =
                if (isSignedIn) {
                    "Local keeps dictation on this device. Cloud sends each utterance to Enclave " +
                        "transcription and falls back to Local if it fails."
                } else {
                    "Local keeps dictation on this device. Sign in to use cloud transcription."
                },
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.height(8.dp))
        val modeOptions = transcriptionModeOptions(isSignedIn)
        EnclaveSegmentedControl(
            options = modeOptions.map { it.displayName },
            selectedIndex = modeOptions.indexOf(transcriptionMode).coerceAtLeast(0),
            onOptionSelected = { index -> onTranscriptionModeChange(modeOptions[index]) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Dictation style",
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Polished cleanup applies when you dictate a prompt. Your raw words are kept so you can undo the cleanup.",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.height(8.dp))
        EnclaveSegmentedControl(
            options = DictationStyleUi.entries.map { it.displayName },
            selectedIndex = dictationStyle.ordinal,
            onOptionSelected = { index -> onDictationStyleChange(DictationStyleUi.entries[index]) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
        )
    }
}

@Preview(showBackground = true, name = "Dictation Settings - Signed In")
@Composable
private fun PreviewDictationSettingsSignedIn() {
    EnclaveTheme(darkTheme = true) {
        DictationSettingsSection(
            transcriptionMode = TranscriptionModeUi.LOCAL,
            dictationStyle = DictationStyleUi.RAW,
            isSignedIn = true,
            onTranscriptionModeChange = {},
            onDictationStyleChange = {},
        )
    }
}

@Preview(showBackground = true, name = "Dictation Settings - Signed Out")
@Composable
private fun PreviewDictationSettingsSignedOut() {
    EnclaveTheme(darkTheme = true) {
        DictationSettingsSection(
            transcriptionMode = TranscriptionModeUi.LOCAL,
            dictationStyle = DictationStyleUi.POLISHED,
            isSignedIn = false,
            onTranscriptionModeChange = {},
            onDictationStyleChange = {},
        )
    }
}
