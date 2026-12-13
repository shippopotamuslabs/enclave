package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * ENC-430 goldens for the settings main route, in three scenes:
 *
 * - [SettingsMainSample] hosted (the SettingsNavigationRoutes wiring): the
 *   production [SettingsScreen] under `EnclaveGlassHost`, both families x
 *   Light/Dark. Tonal exercises the overlay glass seam (list as haze
 *   source, glazed top bar); Neo renders the solid in-flow bar (glass
 *   disabled in spec).
 * - The same sample UNHOSTED under Tonal (the glass pair): no glass host,
 *   so the bar renders solid — hosted vs solid is the pair that proves the
 *   seam.
 * - [SettingsAppearanceSample]: the rebuilt Appearance section (two
 *   full-width segmented controls) in both families x Light/Dark.
 * - [SettingsAccountSample]: the Account section with a visible subscription
 *   panel above the signed-in panel (ENC-753), proving the stacked panels
 *   keep the shared row gap instead of sitting flush.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */
@PreviewTest
@Preview(name = "SettingsMain Tonal Light", showBackground = true)
@Composable
fun SettingsMainTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { SettingsMainSample(ThemeFamilyUi.Tonal) }
    }
}

@PreviewTest
@Preview(name = "SettingsMain Tonal Dark", showBackground = true)
@Composable
fun SettingsMainTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { SettingsMainSample(ThemeFamilyUi.Tonal) }
    }
}

@PreviewTest
@Preview(name = "SettingsMain Neo Light", showBackground = true)
@Composable
fun SettingsMainNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { SettingsMainSample(ThemeFamilyUi.NeoBrutalist) }
    }
}

@PreviewTest
@Preview(name = "SettingsMain Neo Dark", showBackground = true)
@Composable
fun SettingsMainNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { SettingsMainSample(ThemeFamilyUi.NeoBrutalist) }
    }
}

@PreviewTest
@Preview(name = "SettingsMain Tonal Solid Light", showBackground = true)
@Composable
fun SettingsMainTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SettingsMainSample(ThemeFamilyUi.Tonal)
    }
}

@PreviewTest
@Preview(name = "SettingsMain Tonal Solid Dark", showBackground = true)
@Composable
fun SettingsMainTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SettingsMainSample(ThemeFamilyUi.Tonal)
    }
}

@PreviewTest
@Preview(name = "SettingsAppearance Tonal Light", showBackground = true)
@Composable
fun SettingsAppearanceTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SettingsAppearanceSample(ThemeFamilyUi.Tonal)
    }
}

@PreviewTest
@Preview(name = "SettingsAppearance Tonal Dark", showBackground = true)
@Composable
fun SettingsAppearanceTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SettingsAppearanceSample(ThemeFamilyUi.Tonal)
    }
}

@PreviewTest
@Preview(name = "SettingsAppearance Neo Light", showBackground = true)
@Composable
fun SettingsAppearanceNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsAppearanceSample(ThemeFamilyUi.NeoBrutalist)
    }
}

@PreviewTest
@Preview(name = "SettingsAppearance Neo Dark", showBackground = true)
@Composable
fun SettingsAppearanceNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsAppearanceSample(ThemeFamilyUi.NeoBrutalist)
    }
}

@PreviewTest
@Preview(name = "SettingsAccount Tonal Light", showBackground = true)
@Composable
fun SettingsAccountTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SettingsAccountSample()
    }
}

@PreviewTest
@Preview(name = "SettingsAccount Tonal Dark", showBackground = true)
@Composable
fun SettingsAccountTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SettingsAccountSample()
    }
}

@PreviewTest
@Preview(name = "SettingsAccount Neo Light", showBackground = true)
@Composable
fun SettingsAccountNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsAccountSample()
    }
}

@PreviewTest
@Preview(name = "SettingsAccount Neo Dark", showBackground = true)
@Composable
fun SettingsAccountNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsAccountSample()
    }
}

@Composable
private fun SettingsAccountSample() {
    // Surface supplies the content color the production scaffold provides, so
    // panel titles (which rely on LocalContentColor) render legibly in Dark.
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            AccountSection(
                authState =
                    AuthStateUi.Authenticated(
                        UserProfileUi(
                            uid = "1",
                            displayName = "Sean Brown",
                            email = "sheen.brown@gmail.com",
                            photoUrl = null,
                        ),
                    ),
                subscription = SubscriptionUiState.NotSubscribed,
                isReindexing = false,
                reindexProgress = 0f,
                onLoginClick = {},
                onLogoutClick = {},
                onOpenSubscription = {},
            )
        }
    }
}

@Composable
private fun SettingsAppearanceSample(family: ThemeFamilyUi) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EnclaveSectionHeader(text = "Appearance")
        ThemeFamilySelection(selectedFamily = family, onThemeFamilyChange = {})
        ThemeSelection(selectedTheme = AppThemeUi.SYSTEM, onThemeChange = {})
    }
}

@Composable
private fun SettingsMainSample(family: ThemeFamilyUi) {
    SettingsScreen(
        uiState =
            MockSettingsData.baseUiState.copy(
                home = MockSettingsData.baseUiState.home.copy(themeFamily = family),
            ),
        onCloseClick = {},
        onLoginClick = {},
        onLogoutClick = {},
        onThemeChange = {},
        onHapticResponseChange = {},
        onBackgroundInferenceChange = {},
        onShowDataControlsSheet = {},
        onAutomaticErrorTrackingChange = {},
        onRequestDeleteAllChats = {},
        onConfirmDeleteAllChats = {},
        onRequestDeleteAllMedia = {},
        onConfirmDeleteAllMedia = {},
        onRequestDeleteAllMemories = {},
        onConfirmDeleteAllMemories = {},
        onRequestDeleteAllArtifacts = {},
        onConfirmDeleteAllArtifacts = {},
        onRequestDeleteAccount = {},
        onConfirmDeleteAccount = {},
        onDismissDataControlsConfirmation = {},
        onShowMemoriesSheet = {},
        onAddMemory = {},
        onEditMemory = { _ -> },
        onUpdateMemoryDraft = { _, _ -> },
        onSaveMemory = {},
        onCancelMemoryEdit = {},
        onDeleteMemory = {},
        onShowTosSheet = {},
        onShowFeedbackSheet = {},
        onShowUsageSpendSheet = {},
        onUsageSpendPeriodChange = {},
        onShowOssLicensesSheet = {},
        onShowVisionSettingsSheet = {},
        onNavigateToModelConfigure = {},
        onSetDefaultModel = { _, _, _, _, _, _ -> },
        onShowLocalModelsSheet = {},
        onShowByokSheet = {},
        onNavigateToByokConfigure = {},
        onStartCreateApiModelAsset = {},
        onShowSearchSkillSheet = {},
        onSearchSkillTabChange = {},
        onSearchEnabledChange = {},
        onSearchProviderChange = {},
        onTavilyApiKeyChange = {},
        onClearTavilyApiKey = {},
        onExaApiKeyChange = {},
        onClearExaApiKey = {},
        onUpdateShowSearchProviderSwitchAlert = {},
        onSaveSearchSkillSettings = {},
        onXSearchEnabledChange = {},
        onXApiKeyChange = {},
        onClearXApiKey = {},
        onSaveXSearchSettings = {},
        onSelectApiModelAsset = {},
        onSelectApiModelConfig = {},
        onDeleteApiModelAsset = { _, _ -> },
        onDeleteApiModelConfig = { _, _ -> },
        onShowTtsProvidersSheet = {},
        onNavigateToTtsConfigure = {},
        onStartCreateTtsProviderAsset = {},
        onSelectTtsProviderAsset = {},
        onDeleteTtsProviderAsset = {},
        onShowLiveVoiceProvidersSheet = {},
        onNavigateToLiveVoiceConfigure = {},
        onStartCreateLiveVoiceProviderAsset = {},
        onSelectLiveVoiceProviderAsset = {},
        onDeleteLiveVoiceProviderAsset = {},
        onShowMediaProvidersSheet = {},
        onNavigateToMediaConfigure = {},
        onStartCreateMediaProviderAsset = {},
        onSelectMediaProviderAsset = {},
        onDeleteMediaProviderAsset = {},
        onNavigateToLocalModelConfigure = {},
        onSelectLocalModelAsset = {},
        onSelectLocalModelConfig = {},
        onDeleteLocalModelAsset = {},
        onDeleteLocalModelConfig = {},
        onConfirmDeletionWithReassignment = { _, _, _ -> },
        onDismissDeletionSafety = {},
    )
}
