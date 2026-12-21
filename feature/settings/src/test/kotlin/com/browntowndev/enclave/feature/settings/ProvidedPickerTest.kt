package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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
                localConfigId = null,
                apiConfigId = null,
                providedModelId = "anthropic/claude-sonnet-4.5",
            )
            advanceUntilIdle()

            val call = assignments.setDefaultModel.calls.single()
            assertEquals(ModelType.MAIN, call.modelType)
            assertEquals("anthropic/claude-sonnet-4.5", call.providedModelId)
            assertNull(call.localConfigId)
            assertNull(call.apiConfigId)
            assertTrue(!assignmentState.value.isOpen)
        }

    @Test
    fun `provided assets are offered for signed-in chat slots only`() {
        val signedInChat = selectableProvidedAssetsForSlot(ModelTypeUi.MAIN, isSignedIn = true)

        assertEquals(6, signedInChat.size)
        assertEquals("google/gemini-3-flash-preview", signedInChat.first().modelId)
        assertEquals("OpenAI: GPT-5", signedInChat.first { it.modelId == "openai/gpt-5" }.displayName)
    }

    @Test
    fun `provided assets are hidden when signed out or for non-chat slots`() {
        assertTrue(selectableProvidedAssetsForSlot(ModelTypeUi.MAIN, isSignedIn = false).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelTypeUi.TTS, isSignedIn = true).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelTypeUi.IMAGE_GENERATION, isSignedIn = true).isEmpty())
        assertTrue(selectableProvidedAssetsForSlot(ModelTypeUi.VISION, isSignedIn = true).isEmpty())
    }
}
