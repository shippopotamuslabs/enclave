package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class SettingsMediaTasksRedTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `SETTINGS-01 model configuration offers four Studio and Media slots`() {
        composeModelConfiguration(
            assignments =
                listOf(
                    assignment(ModelTypeUi.IMAGE_GENERATION, "Image Generation"),
                    assignment(ModelTypeUi.IMAGE_EDIT, "Image Edit"),
                    assignment(ModelTypeUi.VIDEO_GENERATION, "Video Generation"),
                    assignment(ModelTypeUi.IMAGE_TO_VIDEO, "Image to Video"),
                ),
        )

        composeExtension.onNodeWithText("Image Generation").assertExists()
        composeExtension.onNodeWithText("Image Edit").assertExists()
        composeExtension.onNodeWithText("Video Generation").assertExists()
        composeExtension.onNodeWithText("Image to Video").assertExists()
    }

    @Test
    fun `SETTINGS-02 edit-slot picker filters to EDIT_IMAGE providers`() {
        composeModelConfiguration(
            assignments = listOf(assignment(ModelTypeUi.IMAGE_EDIT, "Image Edit")),
            editingSlot = ModelTypeUi.IMAGE_EDIT,
            mediaAssets =
                listOf(
                    mediaAsset("t2i", "Fal Text Image", MediaCapability.IMAGE, setOf(MediaTask.TEXT_TO_IMAGE)),
                    mediaAsset("edit", "Fal Edit", MediaCapability.IMAGE, setOf(MediaTask.EDIT_IMAGE)),
                    mediaAsset("both", "Fal Both", MediaCapability.IMAGE, setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE)),
                ),
        )

        // ENC-1311: the picker lists providers; the filtered presets sit
        // one level down. Open the fal.ai provider to check membership.
        composeExtension.onNodeWithText("Fal Text Image").assertDoesNotExist()
        composeExtension.onNodeWithText("fal.ai").performClick()
        composeExtension.onNodeWithText("Fal Text Image").assertDoesNotExist()
        composeExtension.onNodeWithText("Fal Edit").assertExists()
        composeExtension.onNodeWithText("Fal Both").assertExists()
    }

    @Test
    fun `SETTINGS-03 image-to-video slot picker filters to IMAGE_TO_VIDEO providers`() {
        // ENC-1315: the three Fal role sheets read enabled picker rows
        // (assignments.mediaPickerAssets), not saved preset rows.
        composeModelConfiguration(
            assignments = listOf(assignment(ModelTypeUi.IMAGE_TO_VIDEO, "Image to Video")),
            editingSlot = ModelTypeUi.IMAGE_TO_VIDEO,
            mediaPickerAssets =
                listOf(
                    mediaAsset("i2v", "Fal Image Video", MediaCapability.VIDEO, setOf(MediaTask.IMAGE_TO_VIDEO)),
                ),
        )

        composeExtension.onNodeWithText("Fal Text Video").assertDoesNotExist()
        composeExtension.onNodeWithText("fal.ai").performClick()
        composeExtension.onNodeWithText("Fal Image Video").assertExists()
    }

    @Test
    fun `SETTINGS-04 provider save persists selected tasks`() =
        runTest {
            val saveMediaProviderUseCase = FakeSaveMediaProviderUseCase()
            val mediaUseCases = FakeSettingsMediaUseCases(saveMediaProvider = saveMediaProviderUseCase)
            val assignmentsUseCases = FakeSettingsAssignmentUseCases()
            val coordinator = mediaProvidersCoordinator(mediaUseCases = mediaUseCases)
            val mediaState =
                MutableStateFlow(
                    MediaProvidersTransientState(
                        assetDraft =
                            MediaProviderAssetUi(
                                id = "edit",
                                displayName = "Fal Edit",
                                provider = ApiProvider.FAL.toAssignmentUi(),
                                capability = MediaCapability.IMAGE.toAssignmentUi(),
                                tasks = setOf(MediaTask.EDIT_IMAGE.toAssignmentUi()),
                                modelName = "fal-ai/flux-pro/kontext",
                                credentialAlias = "alias",
                            ),
                    ),
                )

            coordinator.onSaveMediaProvider(
                scope = this,
                mediaState = mediaState,
                currentApiKey = MutableStateFlow(""),
                assignmentsUseCases = assignmentsUseCases,
                onSuccess = {},
            )
            advanceUntilIdle()

            assertEquals(1, saveMediaProviderUseCase.calls.size)
            assertEquals(
                setOf(MediaTask.EDIT_IMAGE),
                saveMediaProviderUseCase.calls
                    .single()
                    .first.tasks,
            )
            assertEquals(null, saveMediaProviderUseCase.calls.single().second)
        }

    @Test
    fun `SETTINGS-05 edit task set-default targets IMAGE_EDIT slot`() =
        runTest {
            val saveMediaProviderUseCase = FakeSaveMediaProviderUseCase()
            val setDefaultModelUseCase = FakeSetDefaultModelUseCase()
            val mediaUseCases = FakeSettingsMediaUseCases(saveMediaProvider = saveMediaProviderUseCase)
            val assignmentsUseCases = FakeSettingsAssignmentUseCases(setDefaultModel = setDefaultModelUseCase)
            val coordinator = mediaProvidersCoordinator(mediaUseCases = mediaUseCases)
            val mediaState =
                MutableStateFlow(
                    MediaProvidersTransientState(
                        assetDraft =
                            MediaProviderAssetUi(
                                id = "edit",
                                displayName = "Fal Edit",
                                provider = ApiProvider.FAL.toAssignmentUi(),
                                capability = MediaCapability.IMAGE.toAssignmentUi(),
                                tasks = setOf(MediaTask.EDIT_IMAGE.toAssignmentUi()),
                                modelName = "fal-ai/flux-pro/kontext",
                                credentialAlias = "alias",
                                useAsDefault = true,
                            ),
                    ),
                )

            coordinator.onSaveMediaProvider(
                scope = this,
                mediaState = mediaState,
                currentApiKey = MutableStateFlow(""),
                assignmentsUseCases = assignmentsUseCases,
                onSuccess = {},
            )
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        modelType = ModelType.IMAGE_EDIT,
                        target =
                            com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                                .Media(MediaProviderId("edit")),
                    ),
                ),
                setDefaultModelUseCase.calls,
            )
        }

    @Test
    fun `SET-001 Gen3+ installed SDXL appears in local TextToImage assignment options`() {
        val assembler =
            SettingsUiStateAssembler(
                localModelAssetUiMapper = LocalModelAssetUiMapper(),
                apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                ttsProviderAssetUiMapper = TtsProviderAssetUiMapper(),
                mediaProviderAssetUiMapper = MediaProviderAssetUiMapper(),
                apiDiscoveryUiFilter = ApiDiscoveryUiFilter(),
                applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                usageSpendUiMapper = UsageSpendUiMapper(),
                modelPackUiMapper = ModelPackUiMapper(),
            )
        val sdxlPackRow =
            ModelPackSettingsRow(
                pack = ModelPackTestFixtures.sdxlPack(),
                completeness =
                    ModelPackCompleteness(
                        packId = ModelPackTestFixtures.SDXL_PACK_ID,
                        installedCount = 2,
                        totalCount = 2,
                        isComplete = true,
                        members = emptyList(),
                    ),
                isDiffusionSoftDeleted = false,
                areUtilityRegistryEntriesAbsent = false,
                showDownloadAction = false,
                disabledReason = null,
                isEligible = true,
            )
        val assembled =
            assembler.create(
                SettingsUiStateCreateArgs(
                    persistedSettings = SettingsData(),
                    localAssets = listOf(ModelPackTestFixtures.sdxlDiffusionAsset()),
                    apiAssets = emptyList(),
                    ttsAssets = emptyList(),
                    mediaAssets = emptyList(),
                    defaultModels = emptyList(),
                    authState = AuthState.Unauthenticated,
                    sheetVisibility = SheetVisibilityState(),
                    memories = emptyList(),
                    feedbackText = "",
                    localModelsState = LocalModelsTransientState(),
                    apiState = ApiProvidersTransientState(),
                    ttsState = TtsProvidersTransientState(),
                    mediaState = MediaProvidersTransientState(),
                    searchSkillState = SearchSkillTransientState(),
                    assignmentsState = AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.IMAGE_GENERATION),
                    deletionState = DeletionTransientState(),
                    memoriesState = MemoriesTransientState(),
                    dataControlsState = DataControlsTransientState(),
                    currentTavilyApiKey = "",
                    currentExaApiKey = "",
                    currentXApiKey = "",
                    xSearchState = XSearchTransientState(),
                    vaultReauthSheet = VaultReauthSheetState.Hidden,
                    usageSpendSummary =
                        UsageSpendSummary(
                            period = UsagePeriod.LIFETIME,
                            periodStartUtcMs = null,
                            periodEndUtcMs = null,
                            totalCostUsd = BigDecimal.ZERO,
                            telemetryBackedTurnCount = 0,
                            missingCostTurnCount = 0,
                            providerBreakdown = emptyList(),
                        ),
                    modelPackRows = listOf(sdxlPackRow),
                ),
            )

        composeModelConfiguration(
            assignments = assembled.assignments.assignments,
            editingSlot = ModelTypeUi.IMAGE_GENERATION,
            localModels = assembled.localModelsSheet.models,
            modelPacks = assembled.localModelsSheet.modelPacks,
        )

        assertTrue(
            composeExtension
                .onAllNodesWithText(ModelPackTestFixtures.SDXL_PACK_DISPLAY)
                .fetchSemanticsNodes()
                .isNotEmpty(),
        )
        val selectable =
            selectableLocalAssetsForSlot(
                modelType = ModelTypeUi.IMAGE_GENERATION,
                assets = assembled.localModelsSheet.models,
                modelPacks = assembled.localModelsSheet.modelPacks,
            )
        assertEquals(
            listOf(ModelPackTestFixtures.SDXL_CONFIG_ID),
            selectable.single().configurations.map { it.id },
        )
    }

    @Test
    fun `SET-006 Gen3+ installed Juggernaut appears in local Image Edit assignment options`() {
        val assembler =
            SettingsUiStateAssembler(
                localModelAssetUiMapper = LocalModelAssetUiMapper(),
                apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                ttsProviderAssetUiMapper = TtsProviderAssetUiMapper(),
                mediaProviderAssetUiMapper = MediaProviderAssetUiMapper(),
                apiDiscoveryUiFilter = ApiDiscoveryUiFilter(),
                applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                usageSpendUiMapper = UsageSpendUiMapper(),
                modelPackUiMapper = ModelPackUiMapper(),
            )
        val juggernautPackRow =
            ModelPackSettingsRow(
                pack = ModelPackTestFixtures.juggernautPack(),
                completeness =
                    ModelPackCompleteness(
                        packId = ModelPackTestFixtures.JUGGERNAUT_PACK_ID,
                        installedCount = 2,
                        totalCount = 2,
                        isComplete = true,
                        members = emptyList(),
                    ),
                isDiffusionSoftDeleted = false,
                areUtilityRegistryEntriesAbsent = false,
                showDownloadAction = false,
                disabledReason = null,
                isEligible = true,
            )
        val assembled =
            assembler.create(
                SettingsUiStateCreateArgs(
                    persistedSettings = SettingsData(),
                    localAssets = listOf(ModelPackTestFixtures.juggernautDiffusionAsset()),
                    apiAssets = emptyList(),
                    ttsAssets = emptyList(),
                    mediaAssets = emptyList(),
                    defaultModels = emptyList(),
                    authState = AuthState.Unauthenticated,
                    sheetVisibility = SheetVisibilityState(),
                    memories = emptyList(),
                    feedbackText = "",
                    localModelsState = LocalModelsTransientState(),
                    apiState = ApiProvidersTransientState(),
                    ttsState = TtsProvidersTransientState(),
                    mediaState = MediaProvidersTransientState(),
                    searchSkillState = SearchSkillTransientState(),
                    assignmentsState = AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.IMAGE_EDIT),
                    deletionState = DeletionTransientState(),
                    memoriesState = MemoriesTransientState(),
                    dataControlsState = DataControlsTransientState(),
                    currentTavilyApiKey = "",
                    currentExaApiKey = "",
                    currentXApiKey = "",
                    xSearchState = XSearchTransientState(),
                    vaultReauthSheet = VaultReauthSheetState.Hidden,
                    usageSpendSummary =
                        UsageSpendSummary(
                            period = UsagePeriod.LIFETIME,
                            periodStartUtcMs = null,
                            periodEndUtcMs = null,
                            totalCostUsd = BigDecimal.ZERO,
                            telemetryBackedTurnCount = 0,
                            missingCostTurnCount = 0,
                            providerBreakdown = emptyList(),
                        ),
                    modelPackRows = listOf(juggernautPackRow),
                ),
            )

        val selectable =
            selectableLocalAssetsForSlot(
                modelType = ModelTypeUi.IMAGE_EDIT,
                assets = assembled.localModelsSheet.models,
                modelPacks = assembled.localModelsSheet.modelPacks,
            )
        assertEquals(
            listOf(ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID),
            selectable.single().configurations.map { it.id },
        )
        val generationSelectable =
            selectableLocalAssetsForSlot(
                modelType = ModelTypeUi.IMAGE_GENERATION,
                assets = assembled.localModelsSheet.models,
                modelPacks = assembled.localModelsSheet.modelPacks,
            )
        assertTrue(
            generationSelectable.none { asset ->
                asset.configurations.any { it.id == ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID }
            },
        )
    }

    @Test
    fun `SET-007 Gen2 hides Juggernaut from assignment and shows disabled pack reason`() {
        val assembler =
            SettingsUiStateAssembler(
                localModelAssetUiMapper = LocalModelAssetUiMapper(),
                apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                ttsProviderAssetUiMapper = TtsProviderAssetUiMapper(),
                mediaProviderAssetUiMapper = MediaProviderAssetUiMapper(),
                apiDiscoveryUiFilter = ApiDiscoveryUiFilter(),
                applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                usageSpendUiMapper = UsageSpendUiMapper(),
                modelPackUiMapper = ModelPackUiMapper(),
            )
        val juggernautPackRow =
            ModelPackSettingsRow(
                pack = ModelPackTestFixtures.juggernautPack(),
                completeness =
                    ModelPackCompleteness(
                        packId = ModelPackTestFixtures.JUGGERNAUT_PACK_ID,
                        installedCount = 0,
                        totalCount = 2,
                        isComplete = false,
                        members = emptyList(),
                    ),
                isDiffusionSoftDeleted = false,
                areUtilityRegistryEntriesAbsent = true,
                showDownloadAction = false,
                disabledReason = "Requires Snapdragon 8 Gen 3+ with QNN.",
                isEligible = false,
            )
        val assembled =
            assembler.create(
                SettingsUiStateCreateArgs(
                    persistedSettings = SettingsData(),
                    localAssets = listOf(ModelPackTestFixtures.juggernautDiffusionAsset()),
                    apiAssets = emptyList(),
                    ttsAssets = emptyList(),
                    mediaAssets = emptyList(),
                    defaultModels = emptyList(),
                    authState = AuthState.Unauthenticated,
                    sheetVisibility = SheetVisibilityState(),
                    memories = emptyList(),
                    feedbackText = "",
                    localModelsState = LocalModelsTransientState(),
                    apiState = ApiProvidersTransientState(),
                    ttsState = TtsProvidersTransientState(),
                    mediaState = MediaProvidersTransientState(),
                    searchSkillState = SearchSkillTransientState(),
                    assignmentsState = AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.IMAGE_EDIT),
                    deletionState = DeletionTransientState(),
                    memoriesState = MemoriesTransientState(),
                    dataControlsState = DataControlsTransientState(),
                    currentTavilyApiKey = "",
                    currentExaApiKey = "",
                    currentXApiKey = "",
                    xSearchState = XSearchTransientState(),
                    vaultReauthSheet = VaultReauthSheetState.Hidden,
                    usageSpendSummary =
                        UsageSpendSummary(
                            period = UsagePeriod.LIFETIME,
                            periodStartUtcMs = null,
                            periodEndUtcMs = null,
                            totalCostUsd = BigDecimal.ZERO,
                            telemetryBackedTurnCount = 0,
                            missingCostTurnCount = 0,
                            providerBreakdown = emptyList(),
                        ),
                    modelPackRows = listOf(juggernautPackRow),
                ),
            )

        val selectable =
            selectableLocalAssetsForSlot(
                modelType = ModelTypeUi.IMAGE_EDIT,
                assets = assembled.localModelsSheet.models,
                modelPacks = assembled.localModelsSheet.modelPacks,
            )
        assertTrue(
            selectable.none { asset ->
                asset.configurations.any { it.id == ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID }
            },
        )
        assertEquals(
            "Requires Snapdragon 8 Gen 3+ with QNN.",
            assembled.localModelsSheet.modelPacks
                .single()
                .disabledReason,
        )
    }

    @Test
    fun `MUT-03 edit-slot picker excludes text-to-image-only providers`() {
        composeModelConfiguration(
            assignments = listOf(assignment(ModelTypeUi.IMAGE_EDIT, "Image Edit")),
            editingSlot = ModelTypeUi.IMAGE_EDIT,
            mediaAssets =
                listOf(
                    mediaAsset("t2i", "Fal Text Image", MediaCapability.IMAGE, setOf(MediaTask.TEXT_TO_IMAGE)),
                    mediaAsset("edit", "Fal Edit", MediaCapability.IMAGE, setOf(MediaTask.EDIT_IMAGE)),
                ),
        )

        composeExtension.onNodeWithText("Fal Text Image").assertDoesNotExist()
        composeExtension.onNodeWithText("Fal Edit").assertExists()
        assertEquals(1, composeExtension.onAllNodesWithText("Fal Edit").fetchSemanticsNodes().size)
    }

    private fun composeModelConfiguration(
        assignments: List<DefaultModelAssignmentUi>,
        editingSlot: ModelTypeUi? = null,
        mediaAssets: List<MediaProviderAssetUi> = emptyList(),
        mediaPickerAssets: List<MediaProviderAssetUi> = emptyList(),
        localModels: List<LocalModelAssetUi> = emptyList(),
        modelPacks: List<ModelPackUi> = emptyList(),
    ) {
        composeExtension.setContent {
            EnclaveTheme {
                ModelConfigurationScreen(
                    uiState =
                        SettingsUiState(
                            assignments =
                                ModelAssignmentsUiState(
                                    assignments = assignments,
                                    isDialogOpen = editingSlot != null,
                                    editingSlot = editingSlot,
                                    mediaPickerAssets = mediaPickerAssets,
                                ),
                            localModelsSheet = LocalModelsSheetUiState(models = localModels, modelPacks = modelPacks),
                            mediaProvidersSheet = MediaProvidersSheetUiState(assets = mediaAssets),
                        ),
                    onNavigateBack = {},
                    onSetDefaultModel = { _, _ -> },
                    onShowAssignmentDialog = { _, _ -> },
                )
            }
        }
    }

    private fun mediaProvidersCoordinator(mediaUseCases: SettingsMediaUseCases): MediaProvidersCoordinator {
        val errorHandler = FakeViewModelErrorHandler()
        return MediaProvidersCoordinator(
            apiProviderUseCases = FakeSettingsApiProviderUseCases(),
            mediaUseCases = mediaUseCases,
            fetchApiProviderModelDetailUseCase =
                com.browntowndev.enclave.core.testing
                    .FakeFetchApiProviderModelDetailUseCase(),
            errorHandler = errorHandler,
            enrollVaultCredentialByServerIdUseCase =
                com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCaseImpl(
                    com.browntowndev.enclave.core.testing
                        .FakeByokVaultPort(),
                ),
            deleteByokVaultCredentialUseCase =
                com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl(
                    com.browntowndev.enclave.core.testing
                        .FakeByokVaultPort(),
                ),
        )
    }

    private fun assignment(
        modelType: ModelTypeUi,
        label: String,
    ): DefaultModelAssignmentUi =
        DefaultModelAssignmentUi(
            modelType = modelType,
            source = ModelSourceUi.API,
            currentModelName = "None Assigned",
            displayLabel = label,
        )

    private fun mediaAsset(
        id: String,
        name: String,
        capability: MediaCapability,
        tasks: Set<MediaTask>,
    ): MediaProviderAssetUi =
        MediaProviderAsset(
            id = MediaProviderId(id),
            displayName = name,
            provider = ApiProvider.FAL,
            capability = capability,
            modelName = "fal-ai/$id",
            credentialAlias = "alias",
            tasks = tasks,
        ).let {
            MediaProviderAssetUi(
                id = it.id.value,
                displayName = it.displayName,
                provider = it.provider.toAssignmentUi(),
                capability = it.capability.toAssignmentUi(),
                tasks = it.tasks.map { it.toAssignmentUi() }.toSet(),
                modelName = it.modelName.orEmpty(),
                credentialAlias = it.credentialAlias,
            )
        }
}
