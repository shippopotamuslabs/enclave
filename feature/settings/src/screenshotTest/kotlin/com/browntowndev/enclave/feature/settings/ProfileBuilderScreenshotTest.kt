package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * ENC-438 goldens for the profile-builder wizard, one hosted sample per
 * step (ModelSelect, FileImport, CostEstimate, AnalysisProgress,
 * ReviewEdit): production [ProfileBuilderScreen] under
 * `EnclaveGlassHost` (the SettingsNavigationRoutes wiring), both
 * families x Light/Dark. Tonal exercises the overlay glass seam (pager
 * content as haze source, glazed back header with the step indicator
 * in the top-bar bottom slot); Neo renders the solid in-flow header.
 * The Model sample UNHOSTED under Tonal is the glass pair (solid
 * header, step indicator still in the top bar).
 *
 * Robolectric goldens prove tint/translucency, not a real blur of
 * detailed content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "ProfileBuilder Model Tonal Light", showBackground = true)
@Composable
fun ProfileBuilderModelTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ProfileBuilderSample(step = 0) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Model Tonal Dark", showBackground = true)
@Composable
fun ProfileBuilderModelTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ProfileBuilderSample(step = 0) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Files Tonal Light", showBackground = true)
@Composable
fun ProfileBuilderFilesTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ProfileBuilderSample(step = 1) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Files Tonal Dark", showBackground = true)
@Composable
fun ProfileBuilderFilesTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ProfileBuilderSample(step = 1) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Cost Tonal Light", showBackground = true)
@Composable
fun ProfileBuilderCostTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ProfileBuilderSample(step = 2) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Cost Tonal Dark", showBackground = true)
@Composable
fun ProfileBuilderCostTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ProfileBuilderSample(step = 2) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Progress Tonal Light", showBackground = true)
@Composable
fun ProfileBuilderProgressTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ProfileBuilderSample(step = 3) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Progress Tonal Dark", showBackground = true)
@Composable
fun ProfileBuilderProgressTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ProfileBuilderSample(step = 3) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Review Tonal Light", showBackground = true)
@Composable
fun ProfileBuilderReviewTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ProfileBuilderSample(step = 4) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Review Tonal Dark", showBackground = true)
@Composable
fun ProfileBuilderReviewTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ProfileBuilderSample(step = 4) }
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Model Tonal Solid Light", showBackground = true)
@Composable
fun ProfileBuilderModelTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ProfileBuilderSample(step = 0)
    }
}

@PreviewTest
@Preview(name = "ProfileBuilder Model Tonal Solid Dark", showBackground = true)
@Composable
fun ProfileBuilderModelTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ProfileBuilderSample(step = 0)
    }
}

@Composable
private fun ProfileBuilderSample(step: Int) {
    // LocalContentColor mirrors the app root; previews have no enclosing
    // content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        ProfileBuilderScreen(
            uiState =
                ProfileBuilderUiState(
                    currentStep = step,
                    configuredModels =
                        listOf(
                            ConfiguredModelUi(
                                id = "cfg-1",
                                displayName = "Main API",
                                modelId = "gpt-5-mini",
                                isMultimodal = false,
                            ),
                            ConfiguredModelUi(
                                id = "cfg-2",
                                displayName = "",
                                modelId = "claude-sonnet-4-5",
                                isMultimodal = true,
                            ),
                        ),
                    selectedConfigId = "cfg-1",
                    selectedFileUris = listOf("content://com.android.providers.media.documents/document/primary%3Achat-export.zip"),
                    selectedFileNames = listOf("chat-export.zip", "conversations.json"),
                    costEstimate =
                        ProfileCostEstimateUi(
                            estimatedInputTokens = 128_400,
                            estimatedOutputTokens = 6_200,
                            estimatedCostUsd = "1.25",
                            selectedConversationCount = 12,
                            totalConversationCount = 340,
                        ),
                    currentPass = 2,
                    totalPasses = 4,
                    profileContent =
                        "Sample profile text for the review step. " +
                            "Interests include long walks and strong opinions about type systems.",
                ),
            callbacks =
                ProfileBuilderScreenCallbacks(
                onBack = {},
                onModelSelected = {},
                onFilesSelected = { _, _ -> },
                onProceedFromFiles = {},
                onStartAnalysis = {},
                onProfileEdited = {},
                onSaveProfile = {},
                onGoToStep = {},
                ),
        )
    }
}
