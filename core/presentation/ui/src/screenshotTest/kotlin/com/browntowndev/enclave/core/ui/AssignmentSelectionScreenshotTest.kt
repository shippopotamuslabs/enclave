package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionFooterRow
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionTab
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentTtsConfigList
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/** Screenshot goldens for the assignment sheet states (ENC-1311). */

private val grokTts =
    TtsProviderAssetUi(
        id = "grok-tts-1",
        displayName = "Grok TTS",
        provider = ApiProviderUi.XAI,
        voiceName = "eve",
    )

private val grokTtsFast =
    TtsProviderAssetUi(
        id = "grok-tts-2",
        displayName = "Grok TTS Fast",
        provider = ApiProviderUi.XAI,
        voiceName = "ara",
    )

private val providedTts =
    TtsProviderAssetUi(
        id = "provided-tts",
        displayName = "Enclave Cloud",
        provider = ApiProviderUi.PROVIDED,
        voiceName = "",
    )

@PreviewTest
@Preview(name = "AssignmentProviders Tonal Light", showBackground = true)
@Composable
fun AssignmentProvidersTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        AssignmentProviderListSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentProviders Tonal Dark", showBackground = true)
@Composable
fun AssignmentProvidersTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        AssignmentProviderListSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentPresets Tonal Light", showBackground = true)
@Composable
fun AssignmentPresetsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        AssignmentPresetListSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentPresets Tonal Dark", showBackground = true)
@Composable
fun AssignmentPresetsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        AssignmentPresetListSample()
    }
}

@Composable
private fun AssignmentProviderListSample() {
    Surface(color = EnclaveThemeAccessor.colors.surfaceBase) {
        AssignmentSelectionContent(
            modifier = Modifier.width(360.dp).padding(bottom = 16.dp),
            slotLabel = "Text-to-Speech",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = listOf(grokTts, providedTts),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            initialTab = AssignmentSelectionTab.Tts,
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Composable
private fun AssignmentPresetListSample() {
    Surface(color = EnclaveThemeAccessor.colors.surfaceBase) {
        Column(modifier = Modifier.width(360.dp).padding(bottom = 16.dp)) {
            EnclaveSheetHeader(
                title = "xAI",
                subtitle = "Presets",
                onDismiss = {},
                onBackClick = {},
            )
            AssignmentTtsConfigList(
                assets = listOf(grokTts, grokTtsFast),
                selection = AssignmentSelection.Tts(grokTts.id),
                onSelectionChange = {},
            )
            AssignmentSelectionFooterRow(
                selection = AssignmentSelection.Tts(grokTts.id),
                onDismiss = {},
                onSelect = {},
            )
        }
    }
}
