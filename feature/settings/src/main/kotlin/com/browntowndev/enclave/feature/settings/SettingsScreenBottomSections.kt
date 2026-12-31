package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection

internal fun LazyListScope.settingsToolsItem(
    uiState: SettingsUiState,
    tools: SettingsToolsCallbacks,
) {
    item {
        SettingsToolsSection(
            accountPresence = uiState.home.accountPresence,
            searchSkillEnabled = uiState.searchSkillEditor.enabled,
            xSearchEnabled = uiState.xSearchEditor.enabled,
            callbacks = tools,
        )
    }
}

internal fun LazyListScope.settingsPrivacyItem(
    uiState: SettingsUiState,
    privacy: SettingsPrivacyCallbacks,
) {
    item {
        EnclaveSectionHeader(text = "Data & Privacy")
        EnclaveSettingsSection {
            if (uiState.home.accountPresence == AccountPresenceUi.SIGNED_IN) {
                EnclaveNavRow(
                    title = "Usage & Spend",
                    icon = Icons.Default.BarChart,
                    onClick = { privacy.onShowUsageSpendSheet(true) },
                    modifier = Modifier.testTag("usage_spend_row"),
                )
            }
            EnclaveNavRow(
                title = "Memories",
                icon = Icons.Default.SmartToy,
                onClick = { privacy.onShowMemoriesSheet(true) },
            )
            EnclaveNavRow(
                title = "Data Controls",
                icon = Icons.Default.Shield,
                onClick = { privacy.onShowDataControlsSheet(true) },
            )
        }
    }
}

internal fun LazyListScope.settingsAboutItem(about: SettingsAboutCallbacks) {
    item {
        EnclaveSectionHeader(text = "About")
        EnclaveSettingsSection {
            EnclaveNavRow(
                title = "Terms of Service",
                icon = Icons.Default.Info,
                onClick = { about.onShowTosSheet(true) },
            )
            EnclaveNavRow(
                title = "Feedback",
                icon = Icons.Default.Feedback,
                onClick = { about.onShowFeedbackSheet(true) },
            )
            EnclaveNavRow(
                title = "Licenses & Attributions",
                icon = Icons.Default.Info,
                onClick = { about.onShowOssLicensesSheet(true) },
            )
        }
    }
}

// ENC-583: Advanced collects every provider-key (BYOK) entry point in
// exactly one place; Models keeps only the default path (assignments and
// on-device models). Rows keep their titles, icons, and callbacks — this
// is regrouping, not a rebuild; delegates and screens are unchanged.
internal fun LazyListScope.settingsAdvancedItem(advanced: SettingsAdvancedCallbacks) {
    item {
        EnclaveSectionHeader(
            text = "Advanced",
            modifier = Modifier.testTag("advanced_section_header"),
        )
        EnclaveSettingsSection {
            EnclaveNavRow(
                title = "BYOK",
                subtitle = "Manage API keys and presets",
                icon = Icons.Default.Cloud,
                onClick = { advanced.onShowByokSheet(true) },
                modifier = Modifier.testTag("byok_row"),
            )
            EnclaveNavRow(
                title = "Text to Speech Models",
                subtitle = "Manage TTS voices and API keys",
                icon = Icons.Default.Vibration,
                onClick = { advanced.onShowTtsProvidersSheet(true) },
                modifier = Modifier.testTag("tts_providers_row"),
            )
            EnclaveNavRow(
                title = "Live Voice",
                subtitle = "Manage realtime speech-to-speech providers",
                icon = Icons.Default.GraphicEq,
                onClick = { advanced.onShowLiveVoiceProvidersSheet(true) },
                modifier = Modifier.testTag("live_voice_row"),
            )
            EnclaveNavRow(
                title = "Media (BYOK)",
                subtitle = "Manage Image and Video generation APIs",
                icon = Icons.Default.Palette,
                onClick = { advanced.onShowMediaProvidersSheet(true) },
                modifier = Modifier.testTag("media_providers_row"),
            )
        }
    }
}

@Composable
internal fun SettingsToolsSection(
    accountPresence: AccountPresenceUi,
    searchSkillEnabled: Boolean,
    xSearchEnabled: Boolean,
    callbacks: SettingsToolsCallbacks,
) {
    EnclaveSectionHeader(text = "Tools")
    EnclaveSettingsSection {
        if (accountPresence == AccountPresenceUi.SIGNED_IN) {
            EnclaveNavRow(
                title = "Search Skills",
                subtitle =
                    when {
                        searchSkillEnabled && xSearchEnabled -> "Web & X Enabled"
                        searchSkillEnabled -> "Web Enabled"
                        xSearchEnabled -> "X Enabled"
                        else -> "Disabled"
                    },
                icon = Icons.Default.Public,
                onClick = { callbacks.onShowSearchSkillSheet(true) },
            )
        }
        EnclaveNavRow(
            title = "Vision",
            subtitle = ModelTypeUi.VISION.toDomain().description,
            icon = Icons.Default.Visibility,
            onClick = { callbacks.onShowVisionSettingsSheet(true) },
        )
        EnclaveNavRow(
            title = "Psychological Profile",
            subtitle = "Build a profile from your AI conversation exports",
            icon = Icons.Default.Psychology,
            onClick = callbacks.onNavigateToProfileBuilder,
        )
    }
}
