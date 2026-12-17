package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.ModelSource

/**
 * ENC-436 goldens for the local-model-configure detail screen and its
 * sheets:
 *
 * - [LocalModelConfigureSample] hosted (the SettingsNavigationRoutes
 *   wiring): production [LocalModelConfigureScreen] under
 *   `EnclaveGlassHost`, both families x Light/Dark. Tonal exercises the
 *   overlay glass seam (content column as haze source, glazed back
 *   header); Neo renders the solid in-flow header. The same sample
 *   UNHOSTED under Tonal is the glass pair (solid header).
 * - [LocalModelsSheetSample], [LocalModelConfigListSheetSample] and
 *   [ReassignmentSample] staged via `EnclaveStagedSheet` around the
 *   production sheet bodies (a live modal sheet records blank in the
 *   harness), both families x Light/Dark. The asset-list sample carries
 *   Complete / Downloading re-download states so the spec `success`
 *   tint and progress affordances render.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of
 * detailed content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "LocalModelConfigure Tonal Light", showBackground = true)
@Composable
fun LocalModelConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { LocalModelConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigure Tonal Dark", showBackground = true)
@Composable
fun LocalModelConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { LocalModelConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigure Neo Light", showBackground = true)
@Composable
fun LocalModelConfigureNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { LocalModelConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigure Neo Dark", showBackground = true)
@Composable
fun LocalModelConfigureNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { LocalModelConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigure Tonal Solid Light", showBackground = true)
@Composable
fun LocalModelConfigureTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        LocalModelConfigureSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigure Tonal Solid Dark", showBackground = true)
@Composable
fun LocalModelConfigureTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        LocalModelConfigureSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelsSheet Tonal Light", showBackground = true)
@Composable
fun LocalModelsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        LocalModelsSheetSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelsSheet Tonal Dark", showBackground = true)
@Composable
fun LocalModelsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        LocalModelsSheetSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelsSheet Neo Light", showBackground = true)
@Composable
fun LocalModelsSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        LocalModelsSheetSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelsSheet Neo Dark", showBackground = true)
@Composable
fun LocalModelsSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        LocalModelsSheetSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigListSheet Tonal Light", showBackground = true)
@Composable
fun LocalModelConfigListSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        LocalModelConfigListSheetSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigListSheet Tonal Dark", showBackground = true)
@Composable
fun LocalModelConfigListSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        LocalModelConfigListSheetSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigListSheet Neo Light", showBackground = true)
@Composable
fun LocalModelConfigListSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        LocalModelConfigListSheetSample()
    }
}

@PreviewTest
@Preview(name = "LocalModelConfigListSheet Neo Dark", showBackground = true)
@Composable
fun LocalModelConfigListSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        LocalModelConfigListSheetSample()
    }
}

@PreviewTest
@Preview(name = "Reassignment Tonal Light", showBackground = true)
@Composable
fun ReassignmentTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ReassignmentSample()
    }
}

@PreviewTest
@Preview(name = "Reassignment Tonal Dark", showBackground = true)
@Composable
fun ReassignmentTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ReassignmentSample()
    }
}

@PreviewTest
@Preview(name = "Reassignment Neo Light", showBackground = true)
@Composable
fun ReassignmentNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ReassignmentSample()
    }
}

@PreviewTest
@Preview(name = "Reassignment Neo Dark", showBackground = true)
@Composable
fun ReassignmentNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ReassignmentSample()
    }
}

@Composable
private fun LocalModelConfigureSample() {
    // LocalContentColor mirrors the app root; previews have no enclosing
    // content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        LocalModelConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    localModelEditor =
                        LocalModelEditorUiState(
                            configDraft =
                                MockSettingsData.localModels[0].configurations[0].copy(
                                    isSystemPreset = false,
                                    // ENC-977: long prompt so the seeded screen exposes
                                    // single-line vs wrapped rendering of the preview field.
                                    systemPrompt =
                                        "You are a careful assistant who answers questions clearly and concisely. " +
                                            "Always explain your reasoning step by step, cite sources when you can, " +
                                            "and ask a clarifying question whenever the request is ambiguous or incomplete.",
                                ),
                        ),
                ),
            modelFormat = MODEL_FORMAT_GGUF,
            onNavigateBack = {},
            onConfigChange = {},
            onSave = {},
        )
    }
}

@Composable
private fun LocalModelsSheetSample() {
    // Staging the asset-list view directly: LocalModelsBottomSheetContent
    // hosts its own EnclaveModalBottomSheet, which records blank nested
    // inside EnclaveStagedSheet.
    EnclaveStagedSheet {
        LocalModelAssetListView(
            modelPacks =
                listOf(
                    ModelPackUi(
                        packId = "sd15-t2i",
                        displayName = "Stable Diffusion 1.5 (NPU)",
                        completenessLabel = "2/2",
                        installedCount = 2,
                        totalCount = 2,
                        showDownloadAction = false,
                        isDiffusionSoftDeleted = false,
                        status = OptionalPackStatusUi.DOWNLOADED,
                        statusLabel = "Downloaded",
                    ),
                    ModelPackUi(
                        packId = "sdxl-t2i",
                        displayName = "Stable Diffusion XL (NPU)",
                        completenessLabel = "0/2",
                        installedCount = 0,
                        totalCount = 2,
                        showDownloadAction = true,
                        isDiffusionSoftDeleted = false,
                        status = OptionalPackStatusUi.DECLINED,
                        statusLabel = "Declined",
                    ),
                    ModelPackUi(
                        packId = "juggernaut-xl-t2i",
                        displayName = "Juggernaut XL (NPU)",
                        completenessLabel = "0/2",
                        installedCount = 0,
                        totalCount = 2,
                        showDownloadAction = true,
                        isDiffusionSoftDeleted = false,
                        status = OptionalPackStatusUi.FAILED,
                        statusLabel = "Download failed",
                    ),
                ),
            localModels = MockSettingsData.localModels,
            availableToDownloadModels =
                listOf(
                    MockSettingsData.localModels[1].copy(
                        metadataId = "removed-1",
                    ),
                ),
            reDownloadStates =
                mapOf(
                    MockSettingsData.localModels[0].metadataId to ReDownloadProgressUi.Complete,
                    MockSettingsData.localModels[1].metadataId to ReDownloadProgressUi.Downloading(0.5f),
                ),
            packReDownloadStates = emptyMap(),
            onDismiss = {},
            onSelectAsset = {},
            onRequestDeleteAsset = {},
            onReDownloadModel = {},
            onDownloadModelPack = {},
            onRequestDeleteModelPack = {},
        )
    }
}

@Composable
private fun LocalModelConfigListSheetSample() {
    EnclaveStagedSheet {
        LocalModelConfigListView(
            asset = MockSettingsData.localModels[0],
            onDismiss = {},
            onBack = {},
            onEditConfig = {},
            onRequestDeleteAsset = {},
            onRequestDeleteConfig = {},
            onAddConfig = {},
        )
    }
}

@Composable
private fun ReassignmentSample() {
    EnclaveStagedSheet {
        ReassignmentView(
            modelTypes = listOf(ModelTypeUi.MAIN, ModelTypeUi.FAST),
            reassignmentOptions =
                listOf(
                    ReassignmentOptionUi(
                        displayName = "Creative",
                        source = ModelSourceUi.ON_DEVICE,
                        providerName = "meta-llama",
                    ),
                    ReassignmentOptionUi(
                        displayName = "GPT-4o",
                        source = ModelSourceUi.API,
                        providerName = "OpenAI",
                    ),
                ),
            onConfirm = { _, _, _ -> },
            onDismiss = {},
        )
    }
}
