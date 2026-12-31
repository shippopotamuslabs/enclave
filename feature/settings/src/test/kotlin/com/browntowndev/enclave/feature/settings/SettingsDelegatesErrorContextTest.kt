package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.settings.ResolvedAssignedModelSelection
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SettingsDelegatesErrorContextTest {
    @Test
    fun `memories setting update throw records bounded error context (ENC-1184)`() =
        runTest {
            val preferencesUseCases = FakeSettingsPreferencesUseCases()
            preferencesUseCases.updateAllowMemories.failure = IllegalStateException("prefs boom")
            val errorHandler = FakeViewModelErrorHandler()
            val delegate = SettingsMemoriesDelegate(preferencesUseCases, FakeSettingsMemoriesUseCases(), errorHandler)

            delegate.onAllowMemoriesChange(CoroutineScope(coroutineContext + SupervisorJob()), enabled = false)
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.memories.setting.update", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to update memories setting", request.devMessage)
        }

    @Test
    fun `set default rejection records validation error type (ENC-1184)`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            assignments.setDefaultModel.outcomeToReturn = SetDefaultModelOutcome.InvalidAssignment("rejected")
            val errorHandler = FakeViewModelErrorHandler()
            val delegate =
                SettingsAssignmentsDelegate(
                    assignments,
                    errorHandler,
                    AssignmentStateHolder(
                        observeProvidedMediaCatalog = assignments.observeProvidedMediaCatalog,
                        errorHandler = errorHandler,
                    ),
                )
            val assignmentState = MutableStateFlow(AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.MAIN))

            delegate.onSetDefaultModel(
                scope = CoroutineScope(coroutineContext + SupervisorJob()),
                assignmentState = assignmentState,
                modelType = ModelType.MAIN,
                target = DefaultModelTarget.Provided("anthropic/claude-sonnet-4.5"),
            )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.model.default.set", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.VALIDATION_FAILED, request.errorType)
            assertEquals("Failed to set Synthesis model", request.devMessage)
            assertEquals("Failed to update Synthesis model", request.userMessage)
            // ENC-1311: the failure stays visible inside the still-open
            // sheet, named for the role being edited.
            assertEquals("Failed to update Synthesis model", assignmentState.value.errorMessage)
            assertEquals(true, assignmentState.value.isOpen)
            assertEquals(ModelType.MAIN, assignmentState.value.editingSlot)
        }

    @Test
    fun `set default TTS failure names the Text-to-Speech role and keeps the sheet open (ENC-1311)`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            assignments.setDefaultModel.outcomeToReturn = SetDefaultModelOutcome.InvalidAssignment("rejected")
            val errorHandler = FakeViewModelErrorHandler()
            val delegate =
                SettingsAssignmentsDelegate(
                    assignments,
                    errorHandler,
                    AssignmentStateHolder(
                        observeProvidedMediaCatalog = assignments.observeProvidedMediaCatalog,
                        errorHandler = errorHandler,
                    ),
                )
            val assignmentState = MutableStateFlow(AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.TTS))

            delegate.onSetDefaultModel(
                scope = CoroutineScope(coroutineContext + SupervisorJob()),
                assignmentState = assignmentState,
                modelType = ModelType.TTS,
                target = DefaultModelTarget.Tts(
                    com.browntowndev.enclave.domain.model.config.TtsProviderId("provided-tts"),
                ),
            )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("Failed to update Text-to-Speech model", request.userMessage)
            assertEquals("Failed to set Text-to-Speech model", request.devMessage)
            assertEquals("Failed to update Text-to-Speech model", assignmentState.value.errorMessage)
            assertEquals(true, assignmentState.value.isOpen)
            assertEquals(ModelType.TTS, assignmentState.value.editingSlot)
        }

    @Test
    fun `onSelectModelType opens the dialog and forwards the resolved api asset`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val asset =
                ApiModelAsset(
                    credentials =
                        ApiCredentials(
                            id = ApiCredentialsId("api-1"),
                            displayName = "OpenAI",
                            provider = ApiProvider.OPENAI,
                            credentialAlias = "alias-1",
                        ),
                    configurations = emptyList(),
                )
            assignments.resolveAssignedModelSelection.result = ResolvedAssignedModelSelection(apiAsset = asset)
            val errorHandler = FakeViewModelErrorHandler()
            val holder =
                AssignmentStateHolder(
                    observeProvidedMediaCatalog = assignments.observeProvidedMediaCatalog,
                    errorHandler = errorHandler,
                )
            val delegate = SettingsAssignmentsDelegate(assignments, errorHandler, holder)
            var selected: ApiModelAsset? = null

            delegate.onSelectModelType(this, ModelType.MAIN) { selected = it }
            advanceUntilIdle()

            assertEquals(asset, selected)
            assertEquals(true, holder.assignmentsState.value.isOpen)
            assertEquals(ModelType.MAIN, holder.assignmentsState.value.editingSlot)
        }

    @Test
    fun `onSelectModelType throw records bounded error context`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            assignments.resolveAssignedModelSelection.failure = IllegalStateException("resolve boom")
            val errorHandler = FakeViewModelErrorHandler()
            val holder =
                AssignmentStateHolder(
                    observeProvidedMediaCatalog = assignments.observeProvidedMediaCatalog,
                    errorHandler = errorHandler,
                )
            val delegate = SettingsAssignmentsDelegate(assignments, errorHandler, holder)
            var selected = false

            delegate.onSelectModelType(
                CoroutineScope(coroutineContext + SupervisorJob()),
                ModelType.MAIN,
            ) { selected = true }
            advanceUntilIdle()

            assertEquals(false, selected)

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.model.selection.resolve", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to resolve model selection", request.devMessage)
            assertEquals("", request.userMessage)
            assertEquals(true, holder.assignmentsState.value.isOpen)
        }
}
