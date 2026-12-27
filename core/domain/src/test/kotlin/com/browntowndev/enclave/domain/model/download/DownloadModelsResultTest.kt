package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DownloadModelsResultTest {
    @Test
    fun `hasMissingEssentials is false when modelsToDownload contains only optional assets`() {
        val result =
            DownloadModelsResult(
                allModels = mapOf(ModelType.IMAGE_EDIT to ModelPackTestFixtures.juggernautDiffusionAsset()),
                utilityAssets = listOf(ModelPackTestFixtures.juggernautQnnPackUtilityAsset()),
                modelsToDownload =
                    listOf(
                        optionalChat(),
                        ModelPackTestFixtures.juggernautDiffusionAsset(),
                        ModelPackTestFixtures.juggernautQnnPackUtilityAsset(),
                    ),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(ModelPackTestFixtures.juggernautDiffusionAsset()),
                        partialDownloads = mapOf(ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_FILE to 1024L),
                        allValid = false,
                    ),
            )

        assertFalse(result.hasMissingEssentials)
    }

    @Test
    fun `hasMissingEssentials is true when modelsToDownload includes an essential asset`() {
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = listOf(ModelPackTestFixtures.whisperAsset()),
                modelsToDownload =
                    listOf(
                        ModelPackTestFixtures.juggernautDiffusionAsset(),
                        ModelPackTestFixtures.whisperAsset(),
                    ),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(ModelPackTestFixtures.whisperAsset()),
                        partialDownloads = emptyMap(),
                        allValid = false,
                    ),
            )

        assertTrue(result.hasMissingEssentials)
    }

    @Test
    fun `retainEssentialsOnly strips optional assets from download demand while preserving essentials and metadata`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
        val juggernautQnn = ModelPackTestFixtures.juggernautQnnPackUtilityAsset()
        val chat =
            optionalChat()

        val result =
            DownloadModelsResult(
                allModels =
                    mapOf(
                        ModelType.MAIN to chat,
                        ModelType.IMAGE_EDIT to juggernaut,
                    ),
                utilityAssets = listOf(whisper, juggernautQnn),
                modelsToDownload = listOf(whisper, chat, juggernaut, juggernautQnn),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper, juggernaut),
                        partialDownloads =
                            mapOf(
                                whisper.metadata.localFileName to 100L,
                                chat.metadata.localFileName to 200L,
                            ),
                        allValid = false,
                        invalidModels = listOf(juggernautQnn),
                        directoryError = false,
                    ),
                availableToRedownload = listOf(chat),
                imageGenerationPackMemberSha256s = setOf("gen-sha"),
                imageEditPackMemberSha256s = setOf(juggernaut.metadata.sha256),
            )

        val filtered = DownloadModelsResultFilter.retainEssentialsOnly(result)

        assertTrue(filtered.allModels.isEmpty())
        assertEquals(listOf(whisper), filtered.utilityAssets)
        assertEquals(listOf(whisper), filtered.modelsToDownload)
        assertEquals(listOf(whisper), filtered.scanResult.missingModels)
        assertEquals(mapOf(whisper.metadata.localFileName to 100L), filtered.scanResult.partialDownloads)
        assertTrue(filtered.scanResult.invalidModels.isEmpty())
        assertFalse(filtered.scanResult.allValid)
        assertEquals(listOf(chat), filtered.availableToRedownload)
        assertEquals(setOf("gen-sha"), filtered.imageGenerationPackMemberSha256s)
        assertEquals(setOf(juggernaut.metadata.sha256), filtered.imageEditPackMemberSha256s)
        // Stripped optionals are carried, not discarded (ENC-910), and re-applying is idempotent.
        // The juggernaut diffusion and QNN utility fixtures share a SHA-256, so they dedupe to one.
        assertEquals(listOf(chat, juggernaut), filtered.optionalModelsToDownload)
        assertEquals(
            filtered.optionalModelsToDownload,
            DownloadModelsResultFilter.retainEssentialsOnly(filtered).optionalModelsToDownload,
        )
    }

    @Test
    fun `excludePackMembersForSlot strips suppressed members from carried optionals`() {
        val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
        val chat =
            optionalChat()
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                modelsToDownload = emptyList(),
                scanResult =
                    ModelScanResult(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = true,
                    ),
                optionalModelsToDownload = listOf(juggernaut, chat),
                imageEditPackMemberSha256s = setOf(juggernaut.metadata.sha256),
            )

        val filtered = DownloadModelsResultFilter.excludePackMembersForSlot(ModelType.IMAGE_EDIT, result)

        assertEquals(listOf(chat), filtered.optionalModelsToDownload)
    }

    @Test
    fun `excludePackMembersForSlot strips IMAGE_GENERATION members carried only in optionalModelsToDownload`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val sdxl = ModelPackTestFixtures.sdxlDiffusionAsset()
        val chat =
            optionalChat()
        // Retained shape (ENC-910): demand is essentials-only and the IMAGE_GENERATION pack
        // member lives only in the carried optionals, with no recorded pack-member SHAs, so
        // suppression must derive them from the carried list (fallback path).
        val unfiltered =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = listOf(whisper),
                modelsToDownload = listOf(whisper, sdxl, chat),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper, sdxl, chat),
                        partialDownloads = emptyMap(),
                        allValid = false,
                    ),
            )
        val retained = DownloadModelsResultFilter.retainEssentialsOnly(unfiltered)
        assertTrue(retained.imageGenerationPackMemberSha256s.isEmpty())
        assertEquals(listOf(sdxl, chat), retained.optionalModelsToDownload)

        val filtered = DownloadModelsResultFilter.excludePackMembersForSlot(ModelType.IMAGE_GENERATION, retained)

        assertEquals(listOf(chat), filtered.optionalModelsToDownload)
        assertTrue(sdxl.metadata.sha256 in filtered.imageGenerationPackMemberSha256s)
    }

    @Test
    fun `optionalAssetsToOffer is empty when both lists carry no optionals`() {
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                modelsToDownload = listOf(ModelPackTestFixtures.whisperAsset()),
                scanResult =
                    ModelScanResult(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = true,
                    ),
            )

        assertTrue(result.optionalAssetsToOffer.isEmpty())
    }

    @Test
    fun `optionalAssetsToOffer unions both shapes distinct by SHA and excludes essentials in the carried list`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val chat =
            optionalChat()
        val chatUppercaseSha = chat.copy(metadata = chat.metadata.copy(sha256 = "CHAT-SHA"))
        val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                modelsToDownload = listOf(whisper, chat),
                scanResult =
                    ModelScanResult(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = true,
                    ),
                // Duplicate of the demand chat (case-variant SHA) plus a misplaced essential.
                optionalModelsToDownload = listOf(chatUppercaseSha, whisper, juggernaut),
            )

        assertEquals(listOf(chat, juggernaut), result.optionalAssetsToOffer)
    }

    @Test
    fun `retainEssentialsOnly marks scanResult allValid true when only optional files were missing`() {
        val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
        val result =
            DownloadModelsResult(
                allModels = mapOf(ModelType.IMAGE_EDIT to juggernaut),
                modelsToDownload = listOf(juggernaut),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(juggernaut),
                        partialDownloads = mapOf(juggernaut.metadata.localFileName to 512L),
                        allValid = false,
                        directoryError = false,
                    ),
            )

        val filtered = DownloadModelsResultFilter.retainEssentialsOnly(result)

        assertTrue(filtered.modelsToDownload.isEmpty())
        assertTrue(filtered.scanResult.missingModels.isEmpty())
        assertTrue(filtered.scanResult.partialDownloads.isEmpty())
        assertTrue(filtered.scanResult.allValid)
        assertFalse(filtered.hasMissingEssentials)
        // Optionals-only demand still carries the optional for the download-screen offer.
        assertEquals(listOf(juggernaut), filtered.optionalModelsToDownload)
    }

    @Test
    fun `retainEssentialsOnly preserves directoryError and keeps allValid false`() {
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                modelsToDownload = emptyList(),
                scanResult =
                    ModelScanResult(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = false,
                        directoryError = true,
                    ),
            )

        val filtered = DownloadModelsResultFilter.retainEssentialsOnly(result)

        assertTrue(filtered.scanResult.directoryError)
        assertFalse(filtered.scanResult.allValid)
    }

    @Test
    fun `retainEssentialsOnly drops optional missingOrInvalidFileNames and keeps essential partial names`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
        val chat = optionalChat()
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = listOf(whisper),
                modelsToDownload = listOf(whisper, juggernaut, chat),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(juggernaut),
                        partialDownloads =
                            mapOf(
                                whisper.metadata.localFileName to 100L,
                                juggernaut.metadata.localFileName to 50L,
                            ),
                        allValid = false,
                        invalidModels = listOf(chat),
                        missingOrInvalidFileNames =
                            listOf(
                                whisper.metadata.localFileName,
                                juggernaut.metadata.localFileName,
                                chat.metadata.localFileName,
                                "stray.bin",
                            ),
                    ),
            )

        val filtered = DownloadModelsResultFilter.retainEssentialsOnly(result)

        assertEquals(listOf(whisper.metadata.localFileName), filtered.scanResult.missingOrInvalidFileNames)
        assertFalse(filtered.scanResult.allValid)
    }

    @Test
    fun `retainEssentialsOnly empties missingOrInvalidFileNames when only optionals were missing`() {
        val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                modelsToDownload = listOf(juggernaut),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(juggernaut),
                        partialDownloads = emptyMap(),
                        allValid = false,
                        missingOrInvalidFileNames = listOf(juggernaut.metadata.localFileName),
                    ),
            )

        val filtered = DownloadModelsResultFilter.retainEssentialsOnly(result)

        assertTrue(filtered.scanResult.missingOrInvalidFileNames.isEmpty())
        assertTrue(filtered.scanResult.allValid)
    }

    private fun optionalChat(): LocalModelAsset =
        ModelPackTestFixtures.optionalChatAsset(
            displayName = "Optional Chat",
            huggingFaceModelName = "hf/chat",
            sizeInBytes = 1000L,
        )
}
