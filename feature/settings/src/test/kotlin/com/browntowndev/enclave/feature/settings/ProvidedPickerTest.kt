package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedPickerTest {
    @Test
    fun `selecting a Provided model for a chat slot dispatches the provided catalog id`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val delegate = SettingsAssignmentsDelegate(assignments, FakeViewModelErrorHandler())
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
        val signedInChat = selectableProvidedAssetsForSlot(ModelType.MAIN, isSignedIn = true)

        assertEquals(6, signedInChat.size)
        assertEquals("google/gemini-3-flash-preview", signedInChat.first().modelId)
        assertEquals("OpenAI: GPT-5", signedInChat.first { it.modelId == "openai/gpt-5" }.displayName)
    }

    @Test
    fun `provided assets are hidden when signed out or for non-chat slots`() {
        assertTrue(selectableProvidedAssetsForSlot(ModelType.MAIN, isSignedIn = false).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelType.TTS, isSignedIn = true).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelType.IMAGE_GENERATION, isSignedIn = true).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelType.VISION, isSignedIn = true).isEmpty())
    }

    @Test
    fun `provided tts entry is offered signed-in only and never displaces an existing default`() {
        val mapper = TtsProviderAssetUiMapper()
        val signedOut = providedTtsAssetUi(ttsProviderAssetUiMapper = mapper, isSignedIn = false, isDefault = false)
        assertEquals(null, signedOut)

        val offered = providedTtsAssetUi(ttsProviderAssetUiMapper = mapper, isSignedIn = true, isDefault = false)
        assertEquals("provided-tts", offered?.id)
        assertEquals("Provided", offered?.displayName)
        assertEquals("eve", offered?.voiceName)
        assertEquals(
            com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.PROVIDED,
            offered?.provider,
        )
        assertEquals(false, offered?.useAsDefault)

        val assigned = providedTtsAssetUi(ttsProviderAssetUiMapper = mapper, isSignedIn = true, isDefault = true)
        assertEquals(true, assigned?.useAsDefault)
    }
}
