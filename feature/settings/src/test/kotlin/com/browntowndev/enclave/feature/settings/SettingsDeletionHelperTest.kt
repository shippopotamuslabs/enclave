package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-843: a prepare-step failure is recorded exactly once through the
 * outer launch handler (the inner execute launches keep their own).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class SettingsDeletionHelperTest {
    private val errorHandler = FakeViewModelErrorHandler()
    private val deletionUseCases = FakeSettingsDeletionUseCases()
    private val helper =
        SettingsDeletionHelper(
            deletionUseCases = deletionUseCases,
            reassignmentOptionUiMapper = ReassignmentOptionUiMapper(),
            errorHandler = errorHandler,
        )

    @Test
    fun `prepare failure is reported once as EXPECTED settings model delete`() =
        runTest {
            // FakePrepareModelDeletionUseCase throws when no result is seeded.
            // A supervisor scope mirrors viewModelScope: the launch handler
            // is the single recorder, runTest must not fail on the throw.
            val scope =
                kotlinx.coroutines.CoroutineScope(
                    kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
                )
            val deletionState = MutableStateFlow(DeletionTransientState())

            helper.prepareDeletion(
                scope = scope,
                deletionState = deletionState,
                target = ModelDeletionTarget.ModelPack("pack-1"),
                errorContext =
                    DeletionErrorContext(
                        failureMessage = "Failed to delete model",
                        userMessage = "Failed to delete",
                    ),
            )
            advanceUntilIdle()

            assertEquals(listOf(ModelDeletionTarget.ModelPack("pack-1")), deletionUseCases.prepareModelDeletion.calls)
            assertEquals(1, errorHandler.handledRequests.size)
            val request = errorHandler.handledRequests.single()
            assertEquals("settings.model.delete", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to delete model", request.devMessage)
            assertTrue(request.cause is IllegalStateException)
        }

    @Test
    fun `blocked last model shows alert without any error report`() =
        runTest {
            deletionUseCases.prepareModelDeletion.result =
                com.browntowndev.enclave.application.usecase.settings.PreparedModelDeletion.BlockedLastModel
            val deletionState = MutableStateFlow(DeletionTransientState())

            helper.prepareDeletion(
                scope = this,
                deletionState = deletionState,
                target = ModelDeletionTarget.ModelPack("pack-1"),
                errorContext =
                    DeletionErrorContext(
                        failureMessage = "Failed to delete model",
                        userMessage = "Failed to delete",
                    ),
            )
            advanceUntilIdle()

            assertTrue(deletionState.value.showLastModelAlert)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }
}
