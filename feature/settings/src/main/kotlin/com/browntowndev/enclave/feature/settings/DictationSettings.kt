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
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

internal fun transcriptionModeOptions(accountPresence: AccountPresenceUi): List<TranscriptionModeUi> =
    if (accountPresence == AccountPresenceUi.SIGNED_IN) {
        listOf(TranscriptionModeUi.LOCAL, TranscriptionModeUi.CLOUD)
    } else {
        listOf(TranscriptionModeUi.LOCAL)
    }

@Composable
internal fun DictationSettingsSection(
    transcriptionMode: TranscriptionModeUi,
    dictationStyle: DictationStyleUi,
    accountPresence: AccountPresenceUi,
    onTranscriptionModeChange: (TranscriptionModeUi) -> Unit,
    onDictationStyleChange: (DictationStyleUi) -> Unit,
) {
    EnclaveSettingsSection {
        DictationRowCard(
            title = "Transcription",
            description =
                if (accountPresence == AccountPresenceUi.SIGNED_IN) {
                    "Local keeps dictation on this device. Cloud sends each utterance to Enclave " +
                        "transcription and falls back to Local if it fails."
                } else {
                    "Local keeps dictation on this device."
                },
        ) {
            val modeOptions = transcriptionModeOptions(accountPresence)
            EnclaveSegmentedControl(
                options = modeOptions.map { it.displayName },
                selectedIndex = modeOptions.indexOf(transcriptionMode).coerceAtLeast(0),
                onOptionSelected = { index -> onTranscriptionModeChange(modeOptions[index]) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        DictationRowCard(
            title = "Dictation style",
            description = "Polished cleanup applies when you dictate a prompt. Your raw words are kept so you can undo the cleanup.",
        ) {
            EnclaveSegmentedControl(
                options = DictationStyleUi.entries.map { it.displayName },
                selectedIndex = dictationStyle.ordinal,
                onOptionSelected = { index -> onDictationStyleChange(DictationStyleUi.entries[index]) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// Same card treatment as sibling Settings rows (EnclaveToggleRow via
// EnclaveSettingsSection): EnclavePanel surface fill + panel shape,
// with the toggle row's 16dp horizontal / 14dp vertical padding.
@Composable
private fun DictationRowCard(
    title: String,
    description: String,
    control: @Composable () -> Unit,
) {
    EnclavePanel {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = title,
                style = EnclaveThemeAccessor.spec.typography.labelLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(8.dp))
            control()
        }
    }
}

@Preview(showBackground = true, name = "Dictation Settings - Signed In")
@Composable
private fun PreviewDictationSettingsSignedIn() {
    EnclaveTheme(darkTheme = true) {
        DictationSettingsSection(
            transcriptionMode = TranscriptionModeUi.LOCAL,
            dictationStyle = DictationStyleUi.RAW,
            accountPresence = AccountPresenceUi.SIGNED_IN,
            onTranscriptionModeChange = {},
            onDictationStyleChange = {},
        )
    }
}

@Preview(showBackground = true, name = "Dictation Settings - No Account")
@Composable
private fun PreviewDictationSettingsSignedOut() {
    EnclaveTheme(darkTheme = true) {
        DictationSettingsSection(
            transcriptionMode = TranscriptionModeUi.LOCAL,
            dictationStyle = DictationStyleUi.POLISHED,
            accountPresence = AccountPresenceUi.NO_ACCOUNT,
            onTranscriptionModeChange = {},
            onDictationStyleChange = {},
        )
    }
}
