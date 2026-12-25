package com.browntowndev.enclave.application.usecase

import com.browntowndev.enclave.application.usecase.settings.UpdateAllowMemoriesUseCase
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class UpdateAllowMemoriesUseCaseTest {
    private lateinit var fakeRepository: FakeSettingsPort
    private lateinit var updateAllowMemoriesUseCase: UpdateAllowMemoriesUseCase

    @BeforeEach
    fun setup() {
        fakeRepository = FakeSettingsPort()
        updateAllowMemoriesUseCase = UpdateAllowMemoriesUseCase(fakeRepository)
    }

    @Test
    fun `invoke updates allow memories to true`() =
        runTest {
            // When
            updateAllowMemoriesUseCase(true)

            // Then
            fakeRepository.verifyUpdateAllowMemoriesCalled(1, true)
        }

    @Test
    fun `invoke updates allow memories to false`() =
        runTest {
            // When
            updateAllowMemoriesUseCase(false)

            // Then
            fakeRepository.verifyUpdateAllowMemoriesCalled(1, false)
        }

    @Test
    fun `invoke can toggle allow memories multiple times`() =
        runTest {
            // When
            updateAllowMemoriesUseCase(false)
            updateAllowMemoriesUseCase(true)
            updateAllowMemoriesUseCase(false)

            // Then
            fakeRepository.verifyUpdateAllowMemoriesCalled(3, false)
        }

    @Test
    fun `invoke throws exception when repository fails`() =
        runTest {
            // Given
            fakeRepository.shouldThrowOnUpdateAllowMemories = true

            // When/Then
            assertThrows(RuntimeException::class.java) {
                runTest { updateAllowMemoriesUseCase(true) }
            }
        }
}
