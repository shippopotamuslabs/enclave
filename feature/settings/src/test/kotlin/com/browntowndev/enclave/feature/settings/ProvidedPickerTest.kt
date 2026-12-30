package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedPickerTest {
    private val roster =
        listOf(
            ProvidedRosterModel(
                modelId = "google/gemini-3-flash-preview",
                displayName = "Google: Gemini 3 Flash Preview",
                isMultimodal = true,
                contextLength = 0,
                promptUsdPerMillion = 0.0,
                completionUsdPerMillion = 0.0,
                supportsReasoning = false,
            ),
            ProvidedRosterModel(
                modelId = "google/gemini-3.1-pro-preview",
                displayName = "Google: Gemini 3.1 Pro Preview",
                isMultimodal = true,
                contextLength = 0,
                promptUsdPerMillion = 0.0,
                completionUsdPerMillion = 0.0,
                supportsReasoning = false,
            ),
            ProvidedRosterModel(
                modelId = "anthropic/claude-sonnet-4.5",
                displayName = "Anthropic: Claude Sonnet 4.5",
                isMultimodal = true,
                contextLength = 0,
                promptUsdPerMillion = 0.0,
                completionUsdPerMillion = 0.0,
                supportsReasoning = false,
            ),
            ProvidedRosterModel(
                modelId = "openai/gpt-5",
                displayName = "OpenAI: GPT-5",
                isMultimodal = true,
                contextLength = 0,
                promptUsdPerMillion = 0.0,
                completionUsdPerMillion = 0.0,
                supportsReasoning = false,
            ),
            ProvidedRosterModel(
                modelId = "deepseek/deepseek-chat-v3.1",
                displayName = "DeepSeek: DeepSeek V3.1",
                isMultimodal = false,
                contextLength = 0,
                promptUsdPerMillion = 0.0,
                completionUsdPerMillion = 0.0,
                supportsReasoning = false,
            ),
            ProvidedRosterModel(
                modelId = "x-ai/grok-4.20",
                displayName = "SpaceXSI: Grok 4.20",
                isMultimodal = true,
                contextLength = 0,
                promptUsdPerMillion = 0.0,
                completionUsdPerMillion = 0.0,
                supportsReasoning = false,
            ),
        )

    private val defaultEnabledIds = roster.map { it.modelId }.toSet()
    @Test
    fun `selecting a Provided model for a chat slot dispatches the provided catalog id`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val delegate =
                SettingsAssignmentsDelegate(
                    assignments,
                    FakeViewModelErrorHandler(),
                    AssignmentStateHolder(
                        observeProvidedMediaCatalog = assignments.observeProvidedMediaCatalog,
                        errorHandler = FakeViewModelErrorHandler(),
                    ),
                )
            val assignmentState = MutableStateFlow(AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.MAIN))

            delegate.onSetDefaultModel(
                scope = this,
                assignmentState = assignmentState,
                modelType = ModelType.MAIN,
                target =
                    com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                        .Provided("anthropic/claude-sonnet-4.5"),
            )
            advanceUntilIdle()

            val call = assignments.setDefaultModel.calls.single()
            assertEquals(ModelType.MAIN, call.modelType)
            assertEquals(
                com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                    .Provided("anthropic/claude-sonnet-4.5"),
                call.target,
            )
            assertTrue(!assignmentState.value.isOpen)
        }

    @Test
    fun `provided assets are offered for signed-in chat slots only`() {
        val signedInChat = selectableProvidedAssetsForSlot(ModelType.MAIN, isSignedIn = true, catalog = roster, defaultEnabledIds = defaultEnabledIds)

        assertEquals(6, signedInChat.size)
        assertEquals("google/gemini-3-flash-preview", signedInChat.first().modelId)
        assertEquals("OpenAI: GPT-5", signedInChat.first { it.modelId == "openai/gpt-5" }.displayName)
    }

    @Test
    fun `seeded store offers only enabled provided models in the picker`() {
        val assets =
            selectableProvidedAssetsForSlot(
                ModelType.MAIN,
                isSignedIn = true,
                enabledModelsState =
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5"),
                        isSeeded = true,
                    ),
                catalog = roster,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(listOf("openai/gpt-5"), assets.map { it.modelId })
    }

    @Test
    fun `unseeded store offers the full provided catalog in the picker`() {
        val assets =
            selectableProvidedAssetsForSlot(
                ModelType.MAIN,
                isSignedIn = true,
                enabledModelsState = EnabledModelsState(),
                catalog = roster,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(6, assets.size)
    }

    @Test
    fun `assigned but disabled model is not offered and not preselected in the picker`() {
        // The assignment guard admitsAssignment has no already-assigned
        // exception: a seeded-disabled model cannot be (re)assigned even
        // to the slot that already holds it, so the picker mirrors that.
        val providedAssets =
            selectableProvidedAssetsForSlot(
                ModelType.MAIN,
                isSignedIn = true,
                enabledModelsState =
                    EnabledModelsState(
                        enabledModelIds = setOf("anthropic/claude-sonnet-4.5"),
                        isSeeded = true,
                    ),
                catalog = roster,
                defaultEnabledIds = defaultEnabledIds,
            )
        val selected =
            selectedProvidedModelIdForEditingSlot(
                assignmentsState =
                    AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.MAIN),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.MAIN,
                            source = ModelSource.PROVIDED,
                            providedModelId = "openai/gpt-5",
                        ),
                    ),
                providedAssets = providedAssets,
            )

        assertEquals(listOf("anthropic/claude-sonnet-4.5"), providedAssets.map { it.modelId })
        assertEquals(null, selected)
    }

    @Test
    fun `provided assets are hidden when signed out or for non-chat slots`() {
        assertTrue(selectableProvidedAssetsForSlot(ModelType.MAIN, isSignedIn = false, catalog = roster, defaultEnabledIds = defaultEnabledIds).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelType.TTS, isSignedIn = true, catalog = roster, defaultEnabledIds = defaultEnabledIds).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelType.IMAGE_GENERATION, isSignedIn = true, catalog = roster, defaultEnabledIds = defaultEnabledIds).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelType.VISION, isSignedIn = true, catalog = roster, defaultEnabledIds = defaultEnabledIds).isEmpty())
    }

    @Test
    fun `provided tts entry is offered signed-in only and never displaces an existing default`() {
        val mapper = TtsProviderAssetUiMapper()
        val signedOut = providedTtsAssetUi(ttsProviderAssetUiMapper = mapper, isSignedIn = false, isDefault = false)
        assertEquals(null, signedOut)

        val offered = providedTtsAssetUi(ttsProviderAssetUiMapper = mapper, isSignedIn = true, isDefault = false)
        assertEquals("provided-tts", offered?.id)
        assertEquals("Enclave Cloud", offered?.displayName)
        assertEquals("", offered?.voiceName)
        assertEquals(
            com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.PROVIDED,
            offered?.provider,
        )
        assertEquals(false, offered?.useAsDefault)

        val assigned = providedTtsAssetUi(ttsProviderAssetUiMapper = mapper, isSignedIn = true, isDefault = true)
        assertEquals(true, assigned?.useAsDefault)
    }
}
