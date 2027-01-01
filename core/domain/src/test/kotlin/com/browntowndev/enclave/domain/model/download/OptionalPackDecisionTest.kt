package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class OptionalPackDecisionTest {
    @Test
    fun `fromStorageValue round-trips known values and defaults unknown or null to NOT_CHOSEN`() {
        assertEquals(OptionalPackDecision.NOT_CHOSEN, OptionalPackDecision.fromStorageValue("not_chosen"))
        assertEquals(OptionalPackDecision.DECLINED, OptionalPackDecision.fromStorageValue("declined"))
        assertEquals(OptionalPackDecision.CHOSEN, OptionalPackDecision.fromStorageValue("chosen"))
        assertEquals(OptionalPackDecision.NOT_CHOSEN, OptionalPackDecision.fromStorageValue(null))
        assertEquals(OptionalPackDecision.NOT_CHOSEN, OptionalPackDecision.fromStorageValue("unknown"))
    }

    @Test
    fun `resolveOptionalPackStatus derives expected state across all combinations`() {
        assertEquals(
            OptionalPackStatus.DECLINED,
            resolveOptionalPackStatus(
                decision = OptionalPackDecision.DECLINED,
                isComplete = false,
                isRegistered = false,
                hasFailedDownload = true,
            ),
        )
        assertEquals(
            OptionalPackStatus.FAILED,
            resolveOptionalPackStatus(
                decision = OptionalPackDecision.CHOSEN,
                isComplete = false,
                isRegistered = false,
                hasFailedDownload = true,
            ),
        )
        assertEquals(
            OptionalPackStatus.DOWNLOADED,
            resolveOptionalPackStatus(
                decision = OptionalPackDecision.DECLINED,
                isComplete = true,
                isRegistered = true,
                hasFailedDownload = true,
            ),
        )
        assertEquals(
            OptionalPackStatus.DOWNLOADED,
            resolveOptionalPackStatus(
                decision = OptionalPackDecision.NOT_CHOSEN,
                isComplete = true,
                isRegistered = true,
                hasFailedDownload = false,
            ),
        )
        assertEquals(
            OptionalPackStatus.CHOSEN,
            resolveOptionalPackStatus(
                decision = OptionalPackDecision.CHOSEN,
                isComplete = false,
                isRegistered = false,
                hasFailedDownload = false,
            ),
        )
        assertEquals(
            OptionalPackStatus.NOT_CHOSEN,
            resolveOptionalPackStatus(
                decision = OptionalPackDecision.NOT_CHOSEN,
                isComplete = false,
                isRegistered = false,
                hasFailedDownload = false,
            ),
        )
    }

    @Test
    fun `resolveOptionalPackId resolves descriptor pack, catalog fallback, standalone asset, and null for essential`() {
        val sd15 = ModelPackTestFixtures.diffusionAsset()
        assertEquals(ModelPackTestFixtures.PACK_ID, resolveOptionalPackId(sd15, catalog = null))

        val customPackMember =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("custom-diff"),
                        huggingFaceModelName = "hf/custom",
                        remoteFileName = "custom-diff.gguf",
                        localFileName = "custom-diff.gguf",
                        sha256 = "custom-diff-sha",
                        sizeInBytes = 100L,
                        modelFileFormat = ModelFileFormat.GGUF,
                        requirement = CatalogAssetRequirement.OPTIONAL,
                    ),
                configurations = emptyList(),
            )
        val catalog =
            ParsedModelCatalog(
                assets = listOf(customPackMember),
                packs =
                    listOf(
                        ModelPack(
                            packId = "custom-pack",
                            displayName = "Custom Pack",
                            slot = ModelType.IMAGE_GENERATION,
                            members = listOf(ModelPackMember(ModelPackRole.DIFFUSION, customPackMember)),
                        ),
                    ),
            )
        assertEquals("custom-pack", resolveOptionalPackId(customPackMember, catalog = catalog))
        assertEquals("custom-pack", resolveCatalogPackId(customPackMember, catalog = catalog))

        val nonDiffusionMember =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("custom-vae"),
                        huggingFaceModelName = "hf/custom",
                        remoteFileName = "custom-vae.gguf",
                        localFileName = "custom-vae.gguf",
                        sha256 = "custom-vae-sha",
                        sizeInBytes = 50L,
                        modelFileFormat = ModelFileFormat.GGUF,
                        requirement = CatalogAssetRequirement.OPTIONAL,
                    ),
                configurations = emptyList(),
            )
        val catalogWithVae =
            ParsedModelCatalog(
                assets = listOf(customPackMember, nonDiffusionMember),
                packs =
                    listOf(
                        ModelPack(
                            packId = "custom-pack",
                            displayName = "Custom Pack",
                            slot = ModelType.IMAGE_GENERATION,
                            members =
                                listOf(
                                    ModelPackMember(ModelPackRole.DIFFUSION, customPackMember),
                                    ModelPackMember(ModelPackRole.VAE, nonDiffusionMember),
                                ),
                        ),
                    ),
            )
        assertNull(resolveCatalogPackId(nonDiffusionMember, catalog = catalogWithVae))

        val chatAsset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("chat-1"),
                        huggingFaceModelName = "hf/chat",
                        remoteFileName = "chat.gguf",
                        localFileName = "chat.gguf",
                        sha256 = "chat-sha",
                        sizeInBytes = 100L,
                        modelFileFormat = ModelFileFormat.GGUF,
                        requirement = CatalogAssetRequirement.OPTIONAL,
                    ),
                configurations = emptyList(),
            )
        assertEquals("asset:chat.gguf", resolveOptionalPackId(chatAsset, catalog = catalog))
        assertNull(resolveOptionalPackId(ModelPackTestFixtures.whisperAsset(), catalog = catalog))
    }

    @Test
    fun `optionalPackDecisionIds covers optional packs and standalone assets with fallback keys`() {
        val diffusion = ModelPackTestFixtures.diffusionAsset()
        val uppercaseShaCopy =
            diffusion.copy(
                metadata = diffusion.metadata.copy(sha256 = diffusion.metadata.sha256.uppercase()),
            )
        val base = ModelPackTestFixtures.standaloneOptionalAsset()
        val localOnly =
            base.copy(
                metadata =
                    base.metadata.copy(
                        remoteFileName = "",
                        localFileName = "local-only.gguf",
                        sha256 = "local-only-sha",
                    ),
            )
        val shaOnly =
            base.copy(
                metadata =
                    base.metadata.copy(
                        remoteFileName = "",
                        localFileName = "",
                        sha256 = "sha-only-sha",
                    ),
            )
        val essentialPack =
            ModelPack(
                packId = "essential-pack",
                displayName = "Essential Pack",
                slot = ModelType.IMAGE_GENERATION,
                members = listOf(ModelPackMember(ModelPackRole.DIFFUSION, ModelPackTestFixtures.whisperAsset())),
                requirement = CatalogAssetRequirement.ESSENTIAL,
            )
        val catalog =
            ParsedModelCatalog(
                assets =
                    listOf(
                        diffusion,
                        uppercaseShaCopy,
                        ModelPackTestFixtures.whisperAsset(),
                        base,
                        localOnly,
                        shaOnly,
                    ),
                packs = listOf(ModelPackTestFixtures.sd15Pack(), essentialPack),
            )

        assertEquals(
            setOf(
                ModelPackTestFixtures.PACK_ID,
                "asset:${ModelPackTestFixtures.STANDALONE_OPTIONAL_FILE}",
                "asset:local-only.gguf",
                "asset:sha-only-sha",
            ),
            catalog.optionalPackDecisionIds(),
        )
    }

    @Test
    fun `resolveOptionalPackSettingsState derives needs, registration, status, and show flag`() {
        // Incomplete but otherwise clean: needs download, registered, not chosen, shows action.
        assertEquals(
            OptionalPackSettingsState(
                status = OptionalPackStatus.NOT_CHOSEN,
                showDownloadAction = true,
            ),
            resolveOptionalPackSettingsState(
                OptionalPackSettingsInput(
                    decision = OptionalPackDecision.NOT_CHOSEN,
                    isComplete = false,
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = false,
                    hasFailedDownload = false,
                    isEligible = true,
                ),
            ),
        )
        // Complete and clean: downloaded, no action needed or shown.
        assertEquals(
            OptionalPackSettingsState(
                status = OptionalPackStatus.DOWNLOADED,
                showDownloadAction = false,
            ),
            resolveOptionalPackSettingsState(
                OptionalPackSettingsInput(
                    decision = OptionalPackDecision.NOT_CHOSEN,
                    isComplete = true,
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = false,
                    hasFailedDownload = false,
                    isEligible = true,
                ),
            ),
        )
        // Complete but a download failed: still downloaded by status precedence, action shows for retry.
        assertEquals(
            OptionalPackSettingsState(
                status = OptionalPackStatus.DOWNLOADED,
                showDownloadAction = true,
            ),
            resolveOptionalPackSettingsState(
                OptionalPackSettingsInput(
                    decision = OptionalPackDecision.CHOSEN,
                    isComplete = true,
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = false,
                    hasFailedDownload = true,
                    isEligible = true,
                ),
            ),
        )
        // Soft-deleted diffusion: needs download, not registered.
        assertEquals(
            OptionalPackSettingsState(
                status = OptionalPackStatus.NOT_CHOSEN,
                showDownloadAction = true,
            ),
            resolveOptionalPackSettingsState(
                OptionalPackSettingsInput(
                    decision = OptionalPackDecision.NOT_CHOSEN,
                    isComplete = false,
                    isDiffusionSoftDeleted = true,
                    areUtilityRegistryEntriesAbsent = false,
                    hasFailedDownload = false,
                    isEligible = true,
                ),
            ),
        )
        // Absent utility registry entries with an ineligible device: needs download, action hidden.
        assertEquals(
            OptionalPackSettingsState(
                status = OptionalPackStatus.NOT_CHOSEN,
                showDownloadAction = false,
            ),
            resolveOptionalPackSettingsState(
                OptionalPackSettingsInput(
                    decision = OptionalPackDecision.NOT_CHOSEN,
                    isComplete = false,
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = true,
                    hasFailedDownload = false,
                    isEligible = false,
                ),
            ),
        )
        // Declined and incomplete: declined status, action still offered when eligible.
        assertEquals(
            OptionalPackSettingsState(
                status = OptionalPackStatus.DECLINED,
                showDownloadAction = true,
            ),
            resolveOptionalPackSettingsState(
                OptionalPackSettingsInput(
                    decision = OptionalPackDecision.DECLINED,
                    isComplete = false,
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = false,
                    hasFailedDownload = false,
                    isEligible = true,
                ),
            ),
        )
        // Chosen, incomplete, failed: failed status wins over chosen.
        assertEquals(
            OptionalPackSettingsState(
                status = OptionalPackStatus.FAILED,
                showDownloadAction = true,
            ),
            resolveOptionalPackSettingsState(
                OptionalPackSettingsInput(
                    decision = OptionalPackDecision.CHOSEN,
                    isComplete = false,
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = false,
                    hasFailedDownload = true,
                    isEligible = true,
                ),
            ),
        )
    }

    @Test
    fun `QNN utility assets resolve to their pack ids through the domain resolver`() {
        assertEquals(
            LocalImagePackIds.SD15,
            resolveCatalogPackId(ModelPackTestFixtures.sd15QnnPackUtilityAsset(), catalog = null),
        )
        assertEquals(
            LocalImagePackIds.SDXL,
            resolveOptionalPackId(ModelPackTestFixtures.sdxlQnnPackUtilityAsset(), catalog = null),
        )
        assertEquals(
            LocalImagePackIds.JUGGERNAUT,
            resolveOptionalPackId(ModelPackTestFixtures.juggernautQnnPackUtilityAsset(), catalog = null),
        )
        assertEquals(
            LocalImagePackIds.SD15,
            imagePackIdForUtilityType(com.browntowndev.enclave.domain.model.config.UtilityType.SD15_QNN_PACK),
        )
        assertNull(imagePackIdForUtilityType(com.browntowndev.enclave.domain.model.config.UtilityType.WHISPER))
        assertNull(imagePackIdForUtilityType(null))

        val typelessSd15 =
            ModelPackTestFixtures.sd15QnnPackUtilityAsset().copy(
                metadata =
                    ModelPackTestFixtures.sd15QnnPackUtilityAsset().metadata.copy(
                        utilityType = null,
                        sha256 = "custom-sha",
                        localFileName = "custom.zip",
                        remoteFileName = "custom-remote.zip",
                    ),
            )
        val lookup =
            QnnPackUtilityLookup(
                bySha =
                    mapOf(
                        typelessSd15.metadata.sha256.lowercase() to
                            com.browntowndev.enclave.domain.model.config.UtilityType.SD15_QNN_PACK,
                    ),
                byFileName = emptyMap(),
            )
        assertEquals(LocalImagePackIds.SD15, resolveOptionalPackId(typelessSd15, catalog = null, qnnUtilityLookup = lookup))
        assertEquals("asset:custom-remote.zip", resolveOptionalPackId(typelessSd15, catalog = null))
    }
}
