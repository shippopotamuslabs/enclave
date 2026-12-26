package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class SettingsUiStateFactoryTest {
    private lateinit var factory: SettingsUiStateFactory

    @BeforeEach
    fun setup() {
        factory =
            buildSettingsUiStateFactory(
                localModelAssetUiMapper = LocalModelAssetUiMapper(),
                apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                ttsProviderAssetUiMapper = TtsProviderAssetUiMapper(),
                mediaProviderAssetUiMapper = MediaProviderAssetUiMapper(),
                apiDiscoveryUiFilter = ApiDiscoveryUiFilter(),
                applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                usageSpendUiMapper = UsageSpendUiMapper(),
            )
    }

    @Test
    fun `SCN-UI-002 settings ui state factory exposes friendly asset name`() {
        val localAsset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("gemma"),
                        displayName = "Gemma 4 E4B",
                        huggingFaceModelName = "litert-community/gemma-4-E4B-it-litert-lm",
                        remoteFileName = "gemma-4-E4B-it.litertlm",
                        localFileName = "gemma-4-E4B-it.litertlm",
                        sha256 = "gemma-sha",
                        sizeInBytes = 100L,
                        modelFileFormat = ModelFileFormat.LITERTLM,
                    ),
                configurations =
                    listOf(
                        LocalModelConfiguration(
                            id = LocalModelConfigurationId("cfg-fast"),
                            localModelId = LocalModelId("gemma"),
                            displayName = "Fast",
                            maxTokens = 2048,
                            contextWindow = 8192,
                            temperature = 0.7,
                            topP = 0.9,
                            topK = 40,
                            repetitionPenalty = 1.0,
                            systemPrompt = "",
                        ),
                    ),
            )

        val state = factory.create(localAssets = listOf(localAsset), defaults = defaultFactoryArgs())

        assertEquals("Gemma 4 E4B", state.localModelsSheet.models[0].friendlyName)
    }

    // region availableDownloads filtering

    @Test
    fun `availableDownloads contains only soft-deleted models`() {
        val downloadedModel = localAsset(id = "downloaded", withConfig = true)
        val softDeletedModel = localAsset(id = "soft-deleted", withConfig = false)

        val state =
            factory.create(
                localAssets = listOf(downloadedModel, softDeletedModel),
                defaults = defaultFactoryArgs(),
            )

        val downloads = state.localModelsSheet.availableDownloads
        assertEquals(1, downloads.size)
        assertEquals("soft-deleted", downloads[0].metadataId)
        assertTrue(downloads[0].isSoftDeleted)
    }

    @Test
    fun `models contains only non-soft-deleted models`() {
        val downloadedModel = localAsset(id = "downloaded", withConfig = true)
        val softDeletedModel = localAsset(id = "soft-deleted", withConfig = false)

        val state =
            factory.create(
                localAssets = listOf(downloadedModel, softDeletedModel),
                defaults = defaultFactoryArgs(),
            )

        val models = state.localModelsSheet.models
        assertEquals(1, models.size)
        assertEquals("downloaded", models[0].metadataId)
        assertFalse(models[0].isSoftDeleted)
    }

    @Test
    fun `availableDownloads is empty when no models are soft-deleted`() {
        val assets =
            listOf(
                localAsset(id = "model-1", withConfig = true),
                localAsset(id = "model-2", withConfig = true),
            )

        val state = factory.create(localAssets = assets, defaults = defaultFactoryArgs())

        assertTrue(state.localModelsSheet.availableDownloads.isEmpty())
    }

    @Test
    fun `models is empty when all models are soft-deleted`() {
        val assets =
            listOf(
                localAsset(id = "model-1", withConfig = false),
                localAsset(id = "model-2", withConfig = false),
            )

        val state = factory.create(localAssets = assets, defaults = defaultFactoryArgs())

        assertTrue(state.localModelsSheet.models.isEmpty())
        assertEquals(2, state.localModelsSheet.availableDownloads.size)
    }

    @Test
    fun `soft-deleted model does not appear in models section`() {
        val softDeletedModel = localAsset(id = "ghost", withConfig = false)

        val state = factory.create(localAssets = listOf(softDeletedModel), defaults = defaultFactoryArgs())

        val inDownloaded = state.localModelsSheet.models.any { it.metadataId == "ghost" }
        assertFalse(inDownloaded)
    }

    @Test
    fun `downloaded model does not appear in availableDownloads section`() {
        val downloadedModel = localAsset(id = "present", withConfig = true)

        val state = factory.create(localAssets = listOf(downloadedModel), defaults = defaultFactoryArgs())

        val inDownloads = state.localModelsSheet.availableDownloads.any { it.metadataId == "present" }
        assertFalse(inDownloads)
    }

    @Test
    fun `signed in auth state maps user profile to home auth ui`() {
        val profile =
            UserProfile(
                uid = "uid-42",
                displayName = "Alice",
                email = "alice@example.com",
                photoUrl = "https://example.com/photo.png",
            )

        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                authState = AuthState.Authenticated(profile),
            )

        val auth = state.home.auth
        assertTrue(auth is AuthStateUi.Authenticated)
        auth as AuthStateUi.Authenticated
        assertEquals("uid-42", auth.user.uid)
        assertEquals("Alice", auth.user.displayName)
        assertEquals("alice@example.com", auth.user.email)
        assertEquals("https://example.com/photo.png", auth.user.photoUrl)
    }

    @Test
    fun `default model assignments expose slot labels and none assigned placeholders`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.DEFAULT,
                            displayName = "Gemma Default",
                        ),
                    ),
            )

        val default =
            state.assignments.assignments.single { it.modelType == ModelTypeUi.DEFAULT }
        assertEquals("Default", default.displayLabel)
        assertEquals("Gemma Default", default.currentModelName)

        val tts =
            state.assignments.assignments.single { it.modelType == ModelTypeUi.TTS }
        assertEquals("Text-to-Speech", tts.displayLabel)
        assertEquals("None Assigned", tts.currentModelName)

        val vision =
            state.assignments.assignments.single { it.modelType == ModelTypeUi.VISION }
        assertEquals("Vision (API)", vision.displayLabel)
        assertEquals("None Assigned", vision.currentModelName)
    }

    @Test
    fun `visible assignments contain only the default chat slot`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.FAST,
                            displayName = "Legacy Fast",
                        ),
                        DefaultModelAssignment(
                            modelType = ModelType.THINKING,
                            displayName = "Legacy Thinking",
                        ),
                        DefaultModelAssignment(
                            modelType = ModelType.DRAFT_ONE,
                            displayName = "Crew Draft",
                        ),
                        DefaultModelAssignment(
                            modelType = ModelType.MAIN,
                            displayName = "Crew Main",
                        ),
                    ),
            )

        assertEquals(
            listOf(
                ModelTypeUi.DEFAULT,
                ModelTypeUi.TTS,
                ModelTypeUi.LIVE_VOICE,
                ModelTypeUi.IMAGE_GENERATION,
                ModelTypeUi.IMAGE_EDIT,
                ModelTypeUi.VIDEO_GENERATION,
                ModelTypeUi.IMAGE_TO_VIDEO,
                ModelTypeUi.VISION,
            ),
            state.assignments.assignments.map { it.modelType },
        )
        val default =
            state.assignments.assignments.single { it.modelType == ModelTypeUi.DEFAULT }
        assertEquals("Default", default.displayLabel)
        assertEquals("Legacy Fast", default.currentModelName)
    }

    @Test
    fun `live default assignment wins over legacy fast assignment`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.FAST,
                            displayName = "Legacy Fast",
                        ),
                        DefaultModelAssignment(
                            modelType = ModelType.DEFAULT,
                            displayName = "Live Default",
                        ),
                    ),
            )

        val default =
            state.assignments.assignments.single { it.modelType == ModelTypeUi.DEFAULT }
        assertEquals("Live Default", default.currentModelName)
    }

    @Test
    fun `thinking only assignment supplies the default chat slot`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.THINKING,
                            displayName = "Legacy Thinking",
                        ),
                    ),
            )

        val default =
            state.assignments.assignments.single { it.modelType == ModelTypeUi.DEFAULT }
        assertEquals("Default", default.displayLabel)
        assertEquals("Legacy Thinking", default.currentModelName)
    }

    // endregion

    // region helpers

    private fun localAsset(
        id: String,
        withConfig: Boolean,
    ): LocalModelAsset {
        val modelId = LocalModelId(id)
        val metadata =
            LocalModelMetadata(
                id = modelId,
                huggingFaceModelName = "test/$id",
                remoteFileName = "$id.gguf",
                localFileName = "$id.gguf",
                sha256 = "abc",
                sizeInBytes = 1_000_000L,
                modelFileFormat = ModelFileFormat.GGUF,
            )
        val configs =
            if (withConfig) {
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId("$id-cfg"),
                        localModelId = modelId,
                        displayName = "Default",
                        maxTokens = 4096,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.95,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "",
                    ),
                )
            } else {
                emptyList()
            }
        return LocalModelAsset(metadata = metadata, configurations = configs)
    }

    private data class FactoryArgs(
        val persistedSettings: SettingsData = SettingsData(),
        val localModelsState: LocalModelsTransientState = LocalModelsTransientState(),
    )

    private fun defaultFactoryArgs() = FactoryArgs()

    private fun SettingsUiStateFactory.create(
        localAssets: List<LocalModelAsset>,
        defaults: FactoryArgs,
        defaultModels: List<DefaultModelAssignment> = emptyList(),
        authState: AuthState = AuthState.Loading,
        entitlementState: EntitlementState = EntitlementState.SignedOut,
        ttsAssets: List<TtsProviderAsset> = emptyList(),
    ) = create(
        SettingsUiStateCreateArgs(
            persistedSettings = defaults.persistedSettings,
            localAssets = localAssets,
            apiAssets = emptyList(),
            ttsAssets = ttsAssets,
            mediaAssets = emptyList(),
            defaultModels = defaultModels,
            authState = authState,
            entitlementState = entitlementState,
            sheetVisibility = SheetVisibilityState(),
            memories = emptyList(),
            feedbackText = "",
            localModelsState = defaults.localModelsState,
            apiState = ApiProvidersTransientState(),
            ttsState = TtsProvidersTransientState(),
            mediaState = MediaProvidersTransientState(),
            searchSkillState = SearchSkillTransientState(),
            assignmentsState = AssignmentDialogTransientState(),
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
        ),
    )

    @Test
    fun `entitled without expiry maps to subscribed without label`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                entitlementState = EntitlementState.Entitled(),
            )

        assertEquals(SubscriptionUiState.Subscribed(expiryLabel = null), state.home.subscription)
    }

    @Test
    fun `entitled with expiry maps to subscribed with active-until label`() {
        val expiry = 1_700_000_000_000L
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                entitlementState = EntitlementState.Entitled(expiryTimeMillis = expiry),
            )

        assertEquals(SubscriptionUiState.Subscribed(expiryLabel = formatSubscriptionExpiry(expiry)), state.home.subscription)
        assertTrue((state.home.subscription as SubscriptionUiState.Subscribed).expiryLabel!!.startsWith("Active until "))
    }

    @Test
    fun `not entitled maps to not subscribed`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                entitlementState = EntitlementState.NotEntitled,
            )

        assertEquals(SubscriptionUiState.NotSubscribed, state.home.subscription)
    }

    @Test
    fun `checking entitlement maps to hidden`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                entitlementState = EntitlementState.Checking,
            )

        assertEquals(SubscriptionUiState.Hidden, state.home.subscription)
    }

    @Test
    fun `unknown entitlement maps to error`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                entitlementState = EntitlementState.Error,
            )

        assertEquals(SubscriptionUiState.Error, state.home.subscription)
    }

    @Test
    fun `signed in tts picker includes Enclave Cloud and manage sheet keeps BYOK only`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                authState =
                    AuthState.Authenticated(
                        UserProfile(uid = "user-1", displayName = null, email = null, photoUrl = null),
                    ),
                ttsAssets = listOf(byokTtsAsset()),
            )

        assertEquals(
            listOf("tts-1", ProvidedTtsAsset.ID.value),
            state.ttsProvidersSheet.pickerAssets.map { it.id },
        )
        assertEquals(listOf("tts-1"), state.ttsProvidersSheet.assets.map { it.id })
    }

    @Test
    fun `no account tts picker hides BYOK and Enclave Cloud entries`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                authState = AuthState.Unauthenticated,
                ttsAssets = listOf(byokTtsAsset()),
            )

        assertEquals(emptyList<String>(), state.ttsProvidersSheet.pickerAssets.map { it.id })
        assertEquals(emptyList<String>(), state.ttsProvidersSheet.assets.map { it.id })
    }

    private fun byokTtsAsset() =
        TtsProviderAsset(
            id = TtsProviderId("tts-1"),
            displayName = "Default OpenAI TTS",
            provider = ApiProvider.OPENAI,
            voiceName = "alloy",
            modelName = null,
            baseUrl = null,
            credentialAlias = "alias-1",
        )

    @Test
    fun `signed out maps to hidden subscription`() {
        val state =
            factory.create(
                localAssets = emptyList(),
                defaults = defaultFactoryArgs(),
                entitlementState = EntitlementState.SignedOut,
            )

        assertEquals(SubscriptionUiState.Hidden, state.home.subscription)
    }

    // endregion
}
