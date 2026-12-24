package com.browntowndev.enclave.application.usecase.provided

import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveProvidedRosterUseCaseTest {
    private fun model(modelId: String) =
        ProvidedRosterModel(
            modelId = modelId,
            displayName = modelId,
            isMultimodal = true,
            contextLength = 400000,
            promptUsdPerMillion = 1.25,
            completionUsdPerMillion = 10.0,
            supportsReasoning = true,
        )

    @Test
    fun `start launches exactly one refresh`() =
        runTest {
            val fake = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(fake)

            useCase.start(TestScope(testScheduler))
            testScheduler.advanceUntilIdle()

            assertEquals(1, fake.refreshCalls)
        }

    @Test
    fun `second start does not launch a second refresh`() =
        runTest {
            val fake = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(fake)

            useCase.start(TestScope(testScheduler))
            useCase.start(TestScope(testScheduler))
            testScheduler.advanceUntilIdle()

            assertEquals(1, fake.refreshCalls)
        }

    @Test
    fun `direct refresh runs exactly once`() =
        runTest {
            val fake = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(fake)

            useCase.refresh()
            useCase.refresh()

            assertEquals(1, fake.refreshCalls)
        }

    @Test
    fun `refresh before start still allows only the one fetch`() =
        runTest {
            val fake = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(fake)

            useCase.refresh()
            useCase.start(TestScope(testScheduler))
            testScheduler.advanceUntilIdle()

            assertEquals(1, fake.refreshCalls)
        }

    @Test
    fun `current returns the single atomic snapshot`() {
        val fake =
            FakeProvidedCatalogPort(
                initialRoster = listOf(model("openai/gpt-5")),
                initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
            )
        val useCase = ObserveProvidedRosterUseCase(fake)

        assertEquals(
            ProvidedRosterSnapshot(
                roster = listOf(model("openai/gpt-5")),
                defaultEnabledModelIds = setOf("openai/gpt-5"),
            ),
            useCase.current(),
        )
        assertEquals(useCase.current(), fake.snapshot.value)
    }
}
