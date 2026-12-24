package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.presentation.navigation.Routes
import com.browntowndev.enclave.presentation.navigation.postOnboardingTargetRoute
import com.browntowndev.enclave.presentation.navigation.requiresDownloadScreen
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppStartupStateTest {
    @Test
    fun `initialRoute should be MODEL_DOWNLOAD when initializationError is not null`() {
        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = null,
                initializationError = "Error",
            )

        assertEquals(Routes.MODEL_DOWNLOAD, readyState.initialRoute)
    }

    @Test
    fun `initialRoute should be MODEL_DOWNLOAD when modelsResult has missing essential asset`() {
        val modelsResult = modelsResult(modelsToDownload = listOf(essentialAsset()))

        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = modelsResult,
            )

        assertEquals(Routes.MODEL_DOWNLOAD, readyState.initialRoute)
    }

    @Test
    fun `initialRoute should be CHAT when modelsResult has only optional modelsToDownload`() {
        val modelsResult =
            modelsResult(
                modelsToDownload =
                    listOf(
                        optionalAsset(),
                        ModelPackTestFixtures.juggernautDiffusionAsset(),
                        ModelPackTestFixtures.juggernautQnnPackUtilityAsset(),
                    ),
            )

        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = modelsResult,
            )

        assertEquals(Routes.CHAT, readyState.initialRoute)
    }

    @Test
    fun `initialRoute should be MODEL_DOWNLOAD when modelsResult is null and scan is pending`() {
        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = null,
            )

        assertEquals(Routes.MODEL_DOWNLOAD, readyState.initialRoute)
    }

    @Test
    fun `initialRoute should be CHAT when no initializationError and modelsToDownload is empty`() {
        val modelsResult = modelsResult(modelsToDownload = emptyList())

        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = modelsResult,
            )

        assertEquals(Routes.CHAT, readyState.initialRoute)
    }

    @Test
    fun `initialRoute should be CHAT when only carried optionals are missing and MODEL_DOWNLOAD when essentials are missing`() {
        val optionalOnlyReadyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = modelsResult(modelsToDownload = emptyList(), optionalModelsToDownload = listOf(optionalAsset())),
            )
        assertEquals(Routes.CHAT, optionalOnlyReadyState.initialRoute)

        val essentialMissingReadyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult =
                    modelsResult(
                        modelsToDownload = listOf(essentialAsset()),
                        optionalModelsToDownload = listOf(optionalAsset()),
                    ),
            )
        assertEquals(Routes.MODEL_DOWNLOAD, essentialMissingReadyState.initialRoute)
    }

    @Test
    fun `initialRoute should be CHAT for Provided default user with missing essentials`() {
        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = modelsResult(modelsToDownload = listOf(essentialAsset())),
                hasProvidedDefault = true,
            )

        assertEquals(Routes.CHAT, readyState.initialRoute)
    }

    @Test
    fun `initialRoute should be CHAT for Provided default user with null modelsResult`() {
        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = null,
                hasProvidedDefault = true,
            )

        assertEquals(Routes.CHAT, readyState.initialRoute)
    }

    @Test
    fun `initialRoute should be MODEL_DOWNLOAD for Provided default user with initialization error`() {
        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = modelsResult(modelsToDownload = emptyList()),
                initializationError = "Error",
                hasProvidedDefault = true,
            )

        assertEquals(Routes.MODEL_DOWNLOAD, readyState.initialRoute)
    }

    @Test
    fun `initialRoute should be MODEL_DOWNLOAD for local user with missing essentials`() {
        val readyState =
            AppStartupState.Ready(
                authState = VaultAuthUiState.Unauthenticated,
                modelsResult = modelsResult(modelsToDownload = listOf(essentialAsset())),
                hasProvidedDefault = false,
            )

        assertEquals(Routes.MODEL_DOWNLOAD, readyState.initialRoute)
    }

    @Test
    fun `postOnboardingTargetRoute reads the provided flag at navigate time`() {
        var hasProvidedDefault = false
        val provider = { hasProvidedDefault }
        val missingEssentials = modelsResult(modelsToDownload = listOf(essentialAsset()))

        assertEquals(Routes.MODEL_DOWNLOAD, postOnboardingTargetRoute(missingEssentials, null, provider))

        // Seeding flips the flag after the graph/provider was built (ENC-588):
        // the navigate-time read must see the new value, not the capture.
        hasProvidedDefault = true
        assertEquals(Routes.CHAT, postOnboardingTargetRoute(missingEssentials, null, provider))
    }

    @Test
    fun `requiresDownloadScreen matches startup gate rules`() {
        val nullResult: DownloadModelsResult? = null
        assertTrue(nullResult.requiresDownloadScreen(initializationError = null))
        assertTrue(modelsResult(modelsToDownload = emptyList()).requiresDownloadScreen("Error"))
        assertTrue(modelsResult(modelsToDownload = listOf(essentialAsset())).requiresDownloadScreen(null))
        assertFalse(modelsResult(modelsToDownload = listOf(optionalAsset())).requiresDownloadScreen(null))
        assertFalse(modelsResult(modelsToDownload = emptyList()).requiresDownloadScreen(null))
    }

    private fun modelsResult(
        modelsToDownload: List<LocalModelAsset>,
        optionalModelsToDownload: List<LocalModelAsset> = emptyList(),
    ): DownloadModelsResult =
        DownloadModelsResult(
            allModels = emptyMap(),
            modelsToDownload = modelsToDownload,
            optionalModelsToDownload = optionalModelsToDownload,
            scanResult =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = emptyMap(),
                    allValid = true,
                ),
        )

    private fun essentialAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("essential-whisper"),
                    huggingFaceModelName = "ggerganov/whisper.cpp",
                    remoteFileName = "ggml-base.en.bin",
                    localFileName = "ggml-base.en.bin",
                    sha256 = "whisper-sha",
                    sizeInBytes = 147_964_211L,
                    modelFileFormat = ModelFileFormat.BIN,
                    utilityType = UtilityType.WHISPER,
                    requirement = CatalogAssetRequirement.ESSENTIAL,
                ),
            configurations = emptyList(),
        )

    private fun optionalAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("test-model"),
                    huggingFaceModelName = "hf/test-model",
                    remoteFileName = "model.litertlm",
                    localFileName = "model.litertlm",
                    sha256 = "abc123",
                    sizeInBytes = 1,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    requirement = CatalogAssetRequirement.OPTIONAL,
                ),
            configurations = emptyList(),
        )
}
